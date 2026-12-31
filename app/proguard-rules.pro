# Правила R8 для release-сборки (minifyEnabled и shrinkResources — app/build.gradle).
#
# В коде приложения отражения нет: экраны, хелперы и хранилище вызываются напрямую.
# Правила ниже нужны библиотекам: BouncyCastle, sshj и slf4j.

# --- BouncyCastle (bcprov-jdk18on, bcpkix-jdk18on, bcutil-jdk18on) ---
# Провайдер "BC" находит реализации алгоритмов по имени класса: список семейств
# (EdEC, MLKEM, RSA, EC …) в BouncyCastleProvider зашит строками, а классы
# …$Mappings регистрируют реализации тоже строками. R8 этих ссылок не видит,
# поэтому нужные семейства держим явно, а остальные удаляются.
# Реально используются только два семейства:
#   EdEC  — Ed25519 (подпись ключей SSH и сертификатов TLS) и X25519 (обмен
#           ключами SSH и TLS: на Android 12 их нет в системном провайдере);
#   MLKEM — ML-KEM-768: гибрид mlkem768x25519-sha256 (sshj) и группа
#           X25519MLKEM768 в TLS 1.3 (BCJSSE).
# RSA, ECDSA, DH, AES и SHA берутся из системного провайдера Android; остальные
# семейства BC (EC, DSA, GOST, SM2, XMSS, FrodoKEM, SLH-DSA и прочие) приложению
# не нужны и вырезаются: это около 2000 классов из 2047 в jcajce.provider.
-keep class org.bouncycastle.jcajce.provider.asymmetric.EdEC$Mappings { *; }
-keep class org.bouncycastle.jcajce.provider.asymmetric.MLKEM$Mappings { *; }
-keep class org.bouncycastle.jcajce.provider.asymmetric.edec.** { *; }
-keep class org.bouncycastle.jcajce.provider.asymmetric.mlkem.** { *; }
# sshj проверяет наличие BouncyCastle через Class.forName и регистрирует провайдер
# по этому имени.
# DH: BCJSSE для DHE-наборов шифров (в том числе TLS 1.0/1.2 со старыми серверами)
# запрашивает у JCE AlgorithmParameters "DiffieHellman". В системе такого имени нет
# (у системного провайдера только "DH"), его даёт семейство DH провайдера BC.
-keep class org.bouncycastle.jcajce.provider.asymmetric.DH$Mappings { *; }
-keep class org.bouncycastle.jcajce.provider.asymmetric.dh.** { *; }
-keep class org.bouncycastle.jce.provider.BouncyCastleProvider { *; }
# Генератор случайных чисел "DEFAULT" провайдера BC (DRBG): его запрашивает
# BCJcaJceHelper при создании ключей ML-KEM (KeyPairGenerator "ML-KEM-768") и sshj.
# Без DRBG ML-KEM не работает: "unable to find DEFAULT DRBG".
-keep class org.bouncycastle.jcajce.provider.drbg.** { *; }
# sshj проверяет наличие BouncyCastle через Class.forName("org.bouncycastle.openssl.PEMDecryptor").
-keep class org.bouncycastle.openssl.PEMDecryptor { *; }
# Ссылки на необязательные классы Java SE (javax.naming) — на Android их нет.
-dontwarn javax.naming.**
-dontwarn org.bouncycastle.**

# --- ML-KEM-768 (гибридный обмен ключами sshj, mlkem768x25519-sha256) ---
# sshj подключает обмен по итогу проверки MLKEM768X25519SHA256.isSupported() во время
# работы (провайдер Bouncy Castle ищется по имени класса), поэтому без явного запрета
# R8 вырезает классы обмена и облегчённые классы ML-KEM, как неиспользуемые.
# Имена не переименовывать: инкапсуляция и распаковка секрета идут по этим классам.
-keep class net.schmizz.sshj.transport.kex.MLKEM768X25519SHA256 { *; }
-keep class net.schmizz.sshj.transport.kex.MLKEM768X25519SHA256$Factory { *; }
-keep class net.schmizz.sshj.transport.kex.MLKEM768 { *; }
-keep class net.schmizz.sshj.common.SshjKEM { *; }
-keep class net.schmizz.sshj.common.SshjKEM$Encapsulated { *; }
-keep class net.schmizz.sshj.common.BouncyCastleKEM { *; }
-keep class net.schmizz.sshj.common.BouncyCastleKEMImpl { *; }
-keep class org.bouncycastle.crypto.kems.MLKEMGenerator { *; }
-keep class org.bouncycastle.crypto.kems.MLKEMExtractor { *; }

# --- TLS для FTPS на Bouncy Castle (BCJSSE) ---
# Провайдер BCJSSE регистрируется в Security по имени "BCJSSE" и объявляет службы
# (SSLContext.TLSv1.3 и другие) в своём конструкторе; реализации служб он создаёт
# сам, напрямую из кода, поэтому R8 видит все нужные классы JSSE и TLS и сохраняет
# только их: серверные классы, DTLS и наборы, которые приложению не нужны,
# удаляются. По имени класса (ReflectionUtil.getDeclaredConstructor) загружаются
# только шесть адаптеров версий Java из SSLSessionUtil и X509TrustManagerUtil —
# их имена нельзя переименовывать и их конструкторы нельзя удалять.
-keep class org.bouncycastle.jsse.provider.ExportSSLSession_7 { *; }
-keep class org.bouncycastle.jsse.provider.ExportSSLSession_8 { *; }
-keep class org.bouncycastle.jsse.provider.ImportSSLSession_7 { *; }
-keep class org.bouncycastle.jsse.provider.ImportSSLSession_8 { *; }
-keep class org.bouncycastle.jsse.provider.ExportX509TrustManager_7 { *; }
-keep class org.bouncycastle.jsse.provider.ImportX509TrustManager_7 { *; }

# --- SMB (smbj) ---
# smbj и его шина событий (mbassador) находят обработчики по аннотациям через отражение;
# имена классов и методов не переименовывать. BouncyCastle для SMB вызывается напрямую
# (лёгкий API org.bouncycastle.crypto), его нужные классы R8 видит по ссылкам.
-keep class com.hierynomus.** { *; }
-dontwarn com.hierynomus.**
-keep class net.engio.mbassy.** { *; }
-dontwarn net.engio.mbassy.**
