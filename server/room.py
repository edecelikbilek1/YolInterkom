"""Passwordless 24 kHz mono room. All membership mutations use the asyncio loop."""
import asyncio
import json
import struct
import time
import re
import unicodedata
import uuid
from collections import deque
from urllib.parse import parse_qs, urlsplit

from websockets.asyncio.server import broadcast
from websockets.exceptions import ConnectionClosed

FRAME = struct.Struct("<480h")
LIMIT = 15
members = {}
# Private per-room-visit token, never included in roster or presence messages.
recent_losses = {}
def presence(kind, rider, exclude=None):
    payload = json.dumps({"presence": kind, "id": rider.id, "name": rider.name})
    broadcast([p for p in members if p is not exclude], payload)



class Rider:
    def __init__(self, name):
        self.name = name
        self.id = uuid.uuid4().hex
        self.frames = deque(maxlen=5)
        self.voice_level = 0
        self.last_voice = -1


def announce():
    roster = [{"id": r.id, "name": r.name} for r in members.values()]
    broadcast(tuple(members), json.dumps({"members": roster}))


async def join(peer):
    name = parse_qs(urlsplit(peer.request.path).query).get("name", [""])[0].strip()
    if not 1 <= len(name) <= 24 or any(unicodedata.category(c).startswith("C") for c in name):
        return await peer.close(1008, "Invalid name")
    token = peer.request.headers.get("X-Ride-Session", "")
    if not re.fullmatch(r"[0-9a-f-]{36}", token):
        token = ""
    now = time.monotonic()
    for expired in [k for k,v in recent_losses.items() if now-v > 86400]:
        recent_losses.pop(expired)
    old = next((p for p,r in members.items() if token and r.token == token), None)
    if old is not None:
        previous = members.pop(old)
        presence("lost", previous)
        asyncio.create_task(old.close(1000, "Replaced"))
    if len(members) >= LIMIT:
        return await peer.close(1008, "Room full")
    rider = Rider(name)
    rider.token = token
    returned = old is not None or recent_losses.pop(token, None) is not None
    intentional_leave = False
    members[peer] = rider
    try:
        await peer.send(json.dumps({"self": rider.id}))
        announce()
        presence("back" if returned else "join", rider, peer)
        async for frame in peer:
            if frame == "leave":
                intentional_leave = True
                await peer.close(1000, "Leave")
                break
            if not isinstance(frame, bytes) or len(frame) != FRAME.size:
                return await peer.close(1003, "Invalid audio")
            rider.frames.append(frame)
    except ConnectionClosed:
        pass
    finally:
        if members.pop(peer, None) is not None:
            if not intentional_leave and peer.close_code not in (1000, 1001, 1003, 1008):
                if token:
                    recent_losses[token] = time.monotonic()
                presence("lost", rider)
            else:
                presence("leave", rider)
            announce()


async def relay():
    loop = asyncio.get_running_loop()
    deadline = loop.time()
    previous = None
    while True:
        now = loop.time()
        active = {}
        for peer, rider in members.items():
            if rider.frames:
                samples = FRAME.unpack(rider.frames.popleft())
                energy = sum(s*s for s in samples) // len(samples)
                if energy > 450**2:
                    rider.last_voice = now
                    rider.voice_level = energy
                if now - rider.last_voice < .35:
                    active[peer] = samples
        talker = max((r for r in members.values() if now-r.last_voice < .6),
                     key=lambda r: r.voice_level, default=None)
        speaker = talker.id if talker else ""
        if speaker != previous:
            broadcast(tuple(members), json.dumps({"speaker": speaker}))
            previous = speaker
        if active:
            total = tuple(map(sum, zip(*active.values())))
            for peer in tuple(members):
                count = len(active) - (peer in active)
                if count and peer.transport.get_write_buffer_size() < FRAME.size * 10:
                    own = active.get(peer)
                    values = (a-b for a, b in zip(total, own)) if own else total
                    payload = FRAME.pack(*(int(v/count) for v in values))
                    broadcast([peer], payload)
        deadline = max(deadline + .020, loop.time())
        await asyncio.sleep(deadline-loop.time())
