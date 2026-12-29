# IsaCell Transfer — Phone Clone / Copy My Data for Android

**Move your data from an old Android phone to a new one over Wi-Fi.** No internet, no cables, no ads. Android 5.0+.

**[⬇ Download the latest APK](../../releases/latest)** · [Español](#español)

## Copies
Photos, videos, music, documents, contacts, call log, calendar, app installers (APK / split APKs) and the WhatsApp local backup and media.

## How it works
The new phone creates a Wi-Fi Direct network (or both use the same Wi-Fi) and shows a QR code. The old phone scans it. Data is encrypted with AES-GCM using the key in the code. If the connection drops, sending again continues where it stopped.

## Limits
Android does not let an app copy other apps' internal data, accounts, passwords, Wi-Fi keys. SMS and SD cards are not copied. WhatsApp restore is decided by WhatsApp (same phone number); its own "Transfer chats" feature is the safest option. The interface is in Spanish.

## Build
`D8_JAR=r8.jar KEY_PASS=... AAPT_JAR=android.jar(API 29+) python3 build.py`
Includes [ZXing](https://github.com/zxing/zxing) core 3.3.3 (Apache 2.0) for QR codes.

## Español
1. Instala la app en los dos teléfonos.
2. En el nuevo toca **Recibir**; en el viejo, **Enviar**.
3. Escanea el código, marca lo que quieres pasar y espera.

## Licencia
MIT — ver [LICENSE](LICENSE).
