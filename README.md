# Yol İnterkom · Android prototipi

Android 12 ve üzeri üç telefon için ortak, eller serbest ses odası. Her sürücü kendi Spotify uygulamasını kullanır. Kask mikrofonu sürekli açıktır. Uygulama yerel veya gelen ses bir eşiği geçince Android'den müziği geçici olarak kısmasını ister. Yaklaşık 0,75 saniye sessizlikten sonra isteği geri çeker. Rüzgâr da eşiği aşabilir. Spotify ve Bluetooth ses profili sonucu cihazda belirler.

## Ortak odayı kurma

İnternetten erişilebilen Linux sunucusu, Docker Compose ve sunucunun genel IP adresine yönlendirilmiş alan adı gerekir. 80 ve 443 TCP portlarını açın. server dizininde aşağıdaki komutları çalıştırın. İlk satırdaki alan adını değiştirin.

    export DOMAIN=interkom.ornek.com
    export ROOM_KEY=$(openssl rand -hex 16)
    docker compose up --build -d

Üç sürücüye wss:// ile başlayan aynı alan adını ve aynı ROOM_KEY değerini iletin. Bu anahtar odaya erişim verir. Oda en fazla üç bağlantı kabul eder. Sunucu sesi kasklara dağıtmak için bellekte işler. Ses kaydı tutmaz. TLS telefon ile sunucu arasındadır. PCM aktarımı sürücü başına iki yön toplamında yaklaşık 230 MB/saat mobil veri kullanabilir (protokol ek yükü hariç). Bu ilk sürüm için internet gerekir.

## APK oluşturma

Mac veya bilgisayarda projeyi Android Studio ile açın. Android SDK 35, JDK 17 ve Gradle 8.9 ile proje kökünde gradle :app:assembleDebug çalıştırın. APK app/build/outputs/apk/debug altında oluşur. Diğer seçenek, ZIP içeriğini kendi GitHub deponuzun köküne koyup dahil edilen Android APK iş akışını çalıştırmaktır. Üç telefona aynı derlemenin APK dosyasını kurun.

## Kaskla ilk deneme

1. Motorlar park halindeyken her kaskı kendi telefonuna arama ve medya sesi açık olarak eşleştirin. İlk denemede kaskların kendi aralarındaki interkom görüşmesini kapatın.
2. Telefonda Spotify'dan bir şarkı başlatın. Yol İnterkom'a sunucu adresi ile oda anahtarını girin, Sürüşe katıl düğmesine dokunun. Mikrofon ve yakındaki cihaz izinlerini verin.
3. Üç telefonda da sürücü sayısı 3 görünmeli. Sırayla konuşun. Telefonu kasktan uzağa koyarak sesin kask mikrofonundan geldiğini, ilk kelimenin duyulduğunu ve müziğin geri yükseldiğini kontrol edin.
4. Ekranlar kilitliyken iki dakika konuşun. Motorlar çalışırken tekrar deneyin. Sürekli kısılma rüzgâr veya motor sesinin konuşma eşiğini aşmasından kaynaklanabilir. Şarkı duruyorsa ya da ses kalitesi değişiyorsa telefon ve kask modelini kaydedin.
5. İnternet veya kask bağlantısı koparsa durduğunuzda uygulamayı açıp yeniden katılın. Otomatik yeniden bağlanma bu prototipte yoktur.
