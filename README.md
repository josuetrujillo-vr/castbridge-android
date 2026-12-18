# CastBridge

Prototipo Android 8+ en español. Sin cuentas de CastBridge, publicidad, backend ni compras. Los servicios y tiendas del fabricante pueden exigir sus propias cuentas. La compatibilidad física está pendiente de validación.

## Uso en casa con Hisense y Roku Stick

En Android 10+ elige **Compartir pantalla** y **Con audio**, autoriza el permiso de audio y luego la proyección. La app usa AudioPlaybackCapture, sin activar el micrófono físico. Algunas apps impiden la captura. El sonido permitido de otras apps del mismo perfil también puede transmitirse. Prueba con un MP4 local que tenga sonido. Comprueba la sincronización y detén la sesión desde la notificación.

Playback.java codifica H.264 y AAC estéreo a 48 kHz. LiveStream.java publica segmentos MPEG-TS en memoria y una lista HLS en /live.m3u8. Hay varios segundos de retardo. Espera unos seis segundos tras iniciar la captura.

- Hisense con Google Cast disponible. Pulsa **Conectar TV**, selecciona el receptor, elige el contenido y pulsa **Enviar a** con el nombre de tu TV.
- Roku Stick. Instala el receptor actualizado como se indica abajo, escribe la URL base que muestra el móvil y elige Pantalla + audio.
- Android 8 y 9. Usa pantalla sin audio o envía el archivo directamente para conservar su sonido. Para seguir usando el móvil en privado elige el archivo.

## Controles y cierre

- En **Transmitir** elige un archivo o comparte la pantalla. La pantalla sin audio usa el enlace local. Para Google Cast con audio espera a que aparezca el botón de envío habilitado.
- En **Mando** se muestran volumen y silencio cuando hay una sesión de Google Cast conectada. Los controles de video corresponden al contenido enviado desde CastBridge. Los perfiles infrarrojos requieren un emisor compatible.
- Prueba **Detener transmisión** por separado desde Transmitir, Mando y la notificación. Comprueba que el video se detenga en la TV y la sesión de Cast se cierre sin otro toque. Repite durante la carga y con la app en segundo plano. Si otra persona cambió el contenido del receptor, su reproducción debe continuar.

## Arquitectura

- Main.java selecciona un documento mediante Android, gestiona Google Cast y comprueba el emisor IR. Options.java configura el Default Media Receiver.
- Share.java mantiene una sesión en primer plano. Un archivo permanece en su proveedor local. Para la pantalla, MediaProjection requiere autorización por sesión. En el modo sin audio, ImageReader produce JPEG de hasta 1280 píxeles en el lado largo según el tamaño inicial, sin audio y con una cadencia máxima aproximada de 8 capturas/s. La rotación puede introducir bandas. Reinicia la sesión en horizontal si hace falta.
- Relay.java escucha en la IPv4 Wi-Fi del teléfono, puerto 8090. Una ruta aleatoria de sesión muestra el visor. Su subruta /media entrega el archivo con rangos HTTP o el JPEG más reciente. La TV debe alcanzar al teléfono. Evita Wi-Fi de invitados con aislamiento, redes públicas y exposición del puerto a Internet.
- Remote.java define tramas de 38 kHz. Se comprueban ConsumerIrManager, hasIrEmitter y los rangos disponibles antes de transmitir. LG y Samsung son perfiles de ejemplo. Verifica con el mando original protocolo, portadora, dirección, orden de bits y pulsos. Para otro protocolo crea su codificador y prueba las tramas antes de añadir un perfil.

El enlace da acceso a cualquiera que lo conozca por HTTP sin cifrar. Durante la duplicación también puede aparecer en la pantalla de la TV. Evita datos privados y notificaciones sensibles. Detener cierra el servidor. Los receptores pueden conservar datos ya descargados o el último cuadro. No hay transcodificación ni evasión de DRM. Para usar el móvil en privado elige un archivo, o una sola app cuando Android ofrezca esa opción.

## Compilar e instalar en Windows

Usa JDK 17, Android SDK Platform 36, Build Tools 35.0.0 y Platform Tools. Abre la raíz en Android Studio o define ANDROID_HOME. local.properties es local y está excluido de Git.

~~~powershell
.\gradlew.bat clean assembleDebug testDebugUnitTest lintDebug
adb devices
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
~~~

Activa la depuración USB y acepta el equipo en el teléfono. Si adb no está en PATH usa el ejecutable de platform-tools. El APK debug es para pruebas. Las pruebas JVM ejercitan HTTP en el puerto local 8090, tramas IR, la interfaz en Android simulado y el cierre con un receptor simulado. No usan hardware.

## Prueba manual

1. Conecta TV y móvil a la misma LAN. Abre CastBridge y permite las notificaciones. Selecciona un JPEG local y copia la URL completa, sin barra final, al navegador de otro equipo. Comprueba la foto y pulsa Detener. La URL anterior debe quedar inaccesible.
2. Elige un MP4 H.264/AAC local y prueba reproducción, audio y búsqueda. Ve a Inicio y abre otra aplicación. Debe continuar el video sin mostrar la otra aplicación. Repite con la pantalla bloqueada y revisa el ahorro de batería del fabricante.
3. En Android TV con Google Cast y móvil con Play Services, pulsa **Conectar TV**, selecciona el receptor y envía el archivo. En **Mando** prueba pausa, reanudación, saltos de 10 segundos, volumen y silencio. Repite con una foto y verifica si la admite el receptor. En Fire TV con Silk prueba el enlace en el navegador. Puede ser necesario pulsar reproducir. No hay integración Matter Casting.
4. Detén el archivo e inicia Compartir pantalla. Prueba cancelar y vuelve a iniciar. Autoriza la proyección y abre la nueva URL en el visor web. Cambia de app y comprueba la actualización de imagen. Detén desde la notificación o Android. Las ventanas protegidas pueden quedar negras. El receptor estándar Cast no ejecuta el visor de pantalla.
5. En equipos con IR apunta hacia el TV, selecciona marca y comprueba volumen antes de encendido. Sin IR debe aparecer el aviso y quedar disponible el control de reproducción de Cast. No hay control universal de la TV por red.
6. Registra modelo y versión de ambos equipos, códec, red, resultado y errores sin compartir URLs activas. Comprueba también pérdida de red y reinicio de sesión.

## Receptores experimentales

**Roku.** Desde la raíz ejecuta `Compress-Archive -Path receivers/roku/* -DestinationPath app/build/roku.zip -Force` después de compilar Android. Instala el ZIP en un Roku de desarrollo mediante su instalador local. El manifest debe estar en la raíz. Escribe la URL de la sesión y elige MP4, Foto, Pantalla o Pantalla + audio. SceneGraph utiliza Video y Poster. No envía ECP desde Android.

**Apple TV.** En macOS crea un proyecto tvOS App con SwiftUI, destino tvOS 17 o posterior. Sustituye el archivo @main por receivers/tvos/CastBridgeApp.swift. En Info añade NSLocalNetworkUsageDescription con el motivo del acceso y NSAppTransportSecurity > NSAllowsLocalNetworking en YES para HTTP local. Configura firma en Xcode, ejecuta en Apple TV, permite la red local e introduce la URL. Prueba las tres opciones y volver con el mando. Es una fuente de ejemplo que requiere un proyecto Xcode. No implementa AirPlay.

## Referencia opcional para distribución fuera de casa

- [Google Play](https://support.google.com/googleplay/android-developer/answer/13392821) exige justificar los tipos de servicio en primer plano aplicables. Documenta connectedDevice y mediaProjection, la acción del usuario y cómo detenerla. Prepara evidencia en video, política de privacidad y declaraciones de datos de los SDK.
- [Apple](https://developer.apple.com/app-store/review/guidelines/) revisa la app tvOS por separado. Usa APIs públicas, explica el acceso local y revisa ATS. No declares certificación AirPlay.
- [Amazon](https://developer.amazon.com/docs/app-submission/test-criteria) exige probar la navegación con mando para una app Fire TV. El visor web no implica una publicación en Amazon Appstore.
- [Roku](https://developer.roku.com/dev/docs/external-control-api) restringe ECP desde apps móviles de terceros. Valida el canal y sus recursos antes de solicitar certificación.
