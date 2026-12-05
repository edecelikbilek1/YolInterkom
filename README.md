# YolInterkom 0.3

Android 12 ve üzeri için internet üzerinden 15 kişilik ortak ses odası. Adını yazıp Odaya gir düğmesine dokun. Aynı sürümü kullanan sürücüler mevcut yolinterkom.onrender.com sunucusunun /v2/ride odasına girer. Bu oda şifresizdir, isimler kimlik doğrulaması sağlamaz. Önceki sürüm ayrı protokol ve oda kullanır.

Kask bağlıysa iletişim sesini kaska, aksi durumda telefona yönlendirir. Mikrofonu kapatabilir veya bildirimden odadan çıkabilirsin. Arama durumunu izlemek için telefon izni gerekir. İsteğe bağlı konuşmacı balonu için Android ayarlarından diğer uygulamaların üzerinde gösterme iznini aç. Ses oturumu ön plan servisiyle sürer ve internet kesintilerinde yeniden bağlanmayı dener.

Aktarım 24 kHz, 16 bit mono PCM, 20 ms paketler kullanır. Destekleyen cihazlarda yankı giderme ve gürültü bastırma etkinleştirilir. Sürekli çift yönlü ses yaklaşık 346 MB/saat ham ağ trafiği oluşturabilir. Uygulama medya oynatıcısını durdurmaz. Kaskın Bluetooth profili, telefon ve diğer uygulamaların ses davranışı gerçek sonucu belirler.

Oda içindeki mod düğmesi sürekli konuşma ve bas-konuş arasında geçiş yapar. Bas-konuş beklemedeyken mikrofon serbesttir. Düğmeyi basılı tutmak geçici ses odağı ister. Müzik uygulamasının durma ve sürdürme davranışı kendi ses odağı desteğine bağlıdır. Arka planda yüzen düğmeyi kullanmak için diğer uygulamalar üzerinde gösterme izni gerekir. Noktalı tutamaç konumu değiştirir.

Odaya katılma, normal ayrılma, bağlantı kaybı ve geri dönüş olayları dört saniyelik bildirimlerle sırayla gösterilir. Beklenmeyen kesinti sunucunun bağlantı kaybını algılamasından sonra görünür. Yeniden bağlanan kişiyi tanımak için her oda ziyareti ayrı bir rastgele kimlik kullanır. Bunun için o kişinin de 0.3 kullanması gerekir.

## Derleme ve sunucu

JDK 17, Android SDK 35, Gradle 8.9 ile kökte gradle :app:assembleDebug çalıştırılır. GitHub Actions aynı derlemeyi yapar. Render, server/Dockerfile ile ilişkili ana daldan dağıtır. Eski odanın ROOM_KEY değeri korunmalıdır. Yeni odada kullanıcı adres veya anahtar girmez.
