# FTMS Initializer

Utilidad Android para inicializar una bicicleta FTMS, verificar que entrega datos y liberar Bluetooth antes de abrir MyWhoosh o entregar la bicicleta manualmente. El caso de referencia es la Bodytone DS25+. La validación de extremo a extremo con la bicicleta queda pendiente.

## Uso

1. Despierta la consola y cierra las demás aplicaciones que estén usando la bicicleta.
2. Concede los permisos y activa Bluetooth. En Android 8–11, activa también la ubicación del sistema para buscar dispositivos BLE.
3. Pulsa **Seleccionar bicicleta** y busca equipos FTMS. Usa la búsqueda ampliada si la bicicleta no aparece. La app recuerda la selección localmente y busca su dirección exacta al reutilizarla. Si la dirección cambia, vuelve a seleccionar la bicicleta.
4. Pulsa **Inicializar** o **Inicializar y abrir MyWhoosh** si está disponible. Pedalea suavemente cuando aparezca la indicación. Con MyWhoosh se necesitan potencia y cadencia positivas en un mismo registro. La entrega manual admite movimiento detectado con las métricas disponibles.
5. Tras el arranque, la app distingue telemetría recibida y pedaleo verificado. Puedes ampliar una vez la ventana de 15 segundos. Si llegó telemetría válida, puedes continuar sin verificar y abrir tu app manualmente.
6. Espera el resultado de la desconexión antes de abrir otra app. Si la bicicleta no confirma la desconexión, FTMS Initializer cierra GATT y ofrece apertura manual.

En **Ajustes** puedes olvidar la bicicleta, elegir el destino y cambiar la preferencia de apertura automática. Activa **Modo diagnóstico** para exportar mediante el selector del sistema un registro temporal de hasta 500 eventos con marcas de tiempo, UUID, comandos, respuestas y fallos. El registro omite nombres, direcciones y datos de frecuencia cardíaca. Las preferencias se guardan en DataStore y se excluyen de la copia en la nube y la migración entre dispositivos.

## Compilación e instalación

| Componente | Versión |
| --- | --- |
| JDK de desarrollo y CI | 21 |
| Gradle wrapper | 9.6.0 |
| Android Gradle Plugin | 9.4.1 |
| Plugin Kotlin Compose | 2.3.21 |
| Android SDK | compileSdk 37, targetSdk 37, minSdk 26 |
| Android SDK Build Tools | 37.0.0 |
| Compose BOM | 2026.02.01 |
| Lifecycle, DataStore, coroutines | 2.9.4, 1.2.1, 1.10.2 |

Instala Android SDK Platform `android-37.0`, Build Tools 37.0.0 y Platform Tools desde Android Studio. Configura `ANDROID_HOME` o el archivo local ignorado `local.properties`. El identificador de aplicación conserva el del proyecto base, `es.jcprieto.ftmsinitializer`, y queda sujeto a la decisión de publicación.

```bash
./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
adb devices -l
adb install -r app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:connectedDebugAndroidTest
```

El APK se genera en `app/build/outputs/apk/debug/app-debug.apk`. La CI valida el wrapper, ejecuta las mismas tres tareas y conserva el APK de depuración como artefacto.

## Arquitectura y decisiones

El trabajo sigue cuatro incrementos. Configuración de compilación, parser y transporte simulado, integración Android con permisos y GATT, y finalmente interfaz y verificación. `ftms/` decodifica paquetes y ensambla fragmentos en una ventana de 2 s desde el primero. El último valor presente prevalece, y un fragmento final cierra el registro. `domain/` consume una cola GATT por sesión y controla las suscripciones, Request Control, Start, la validación y la desconexión. Un timeout termina la sesión. Los reintentos son explícitos y crean otra conexión. En API 37 se usa la nueva configuración de conexión GATT directa, con transporte LE y negociación automática de MTU deshabilitada. En API 33 o superior las escrituras y las notificaciones usan las variantes con arrays de bytes.

La rotación conserva el ViewModel. Salir de la pantalla visible cancela el trabajo BLE. La Activity consume la apertura automática una vez estando reanudada, después del cierre y solo con pedaleo verificado y desconexión confirmada. La app se limita a Request Control y Start. El manifiesto de la aplicación carece de permiso de Internet. Android 12+ usa permisos de dispositivos cercanos con `neverForLocation`, que puede filtrar algunos anuncios.

El [plan de pruebas y matriz de compatibilidad](docs/TEST_PLAN.md) detalla la cobertura y las pruebas físicas pendientes. La compatibilidad con otros modelos es experimental. Consulta el [contrato FTMS](REQUIREMENTS.md) para el protocolo y los límites del diagnóstico inicial con nRF Connect.
