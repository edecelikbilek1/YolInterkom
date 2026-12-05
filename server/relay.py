import asyncio
import hmac
import os
import re
import struct
from http import HTTPStatus
from urllib.parse import urlsplit
import room

from websockets.asyncio.server import serve
from websockets.exceptions import ConnectionClosed

FRAME = struct.Struct("<320h")
members = {}


def authorize(connection, request):
    if urlsplit(request.path).path == "/v2/ride":
        return None
    token = os.environ["ROOM_KEY"]
    credentials = request.headers.get_all("Authorization")
    if len(credentials) != 1 or not hmac.compare_digest(
        credentials[0].encode(), ("Bearer " + token).encode()
    ):
        return connection.respond(HTTPStatus.UNAUTHORIZED, "Private room\n")


async def counts():
    for peer in tuple(members):
        try:
            await peer.send(str(len(members)))
        except ConnectionClosed:
            pass


async def handle(peer):
    if urlsplit(peer.request.path).path == "/v2/ride":
        return await room.join(peer)
    if len(members) >= 3:
        await peer.close(1008, "Room full")
        return
    members[peer] = asyncio.Queue(4)
    try:
        await counts()
        async for data in peer:
            if not isinstance(data, bytes) or len(data) != FRAME.size:
                await peer.close(1003, "Invalid audio")
                break
            queue = members[peer]
            if queue.full():
                queue.get_nowait()
            queue.put_nowait(data)
    except ConnectionClosed:
        pass
    finally:
        members.pop(peer, None)
        await counts()


def mix(frames):
    if len(frames) == 1:
        return frames[0]
    return FRAME.pack(*(max(-32768, min(32767, sum(samples)))
                        for samples in zip(*(FRAME.unpack(f) for f in frames))))


async def deliver(peer, data):
    try:
        await asyncio.wait_for(peer.send(data), .2)
    except (ConnectionClosed, TimeoutError):
        await peer.close()


async def relay():
    loop = asyncio.get_running_loop()
    deadline = loop.time()
    while True:
        frames = {peer: queue.get_nowait() for peer, queue in members.items() if not queue.empty()}
        sends = []
        for peer in tuple(members):
            others = [data for sender, data in frames.items() if sender != peer]
            if others:
                sends.append(deliver(peer, mix(others)))
        await asyncio.gather(*sends)
        deadline = max(deadline + .020, loop.time())
        await asyncio.sleep(deadline - loop.time())


async def main():
    if not re.fullmatch(r"[A-Za-z0-9_-]{16,128}", os.environ.get("ROOM_KEY", "")):
        raise SystemExit("Set ROOM_KEY to a 16–128 character private key")
    async with serve(handle, os.getenv("BIND", "127.0.0.1"), int(os.getenv("PORT", "8765")),
                     process_request=authorize, max_size=room.FRAME.size, compression=None):
        await asyncio.gather(relay(), room.relay())


if __name__ == "__main__":
    asyncio.run(main())
