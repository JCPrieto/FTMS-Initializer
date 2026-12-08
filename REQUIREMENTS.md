# FTMS Initializer — Especificación técnica

**Versión:** 0.1.0 (propuesta) · **Fecha:** 2026-12-08  
**Estado:** requisitos para implementar; aplicación y compatibilidad aún no verificadas.

## 1. Objetivo y alcance

Utilidad Android nativa que inicializa una bicicleta BLE con Fitness Machine Service (FTMS), comprueba su telemetría y libera la conexión antes de abrir una aplicación de ciclismo. Caso de referencia: Bodytone DS25+ con MyWhoosh. El núcleo será genérico para bicicletas FTMS, pero no se prometerá compatibilidad con otros modelos sin pruebas.

MVP: descubrir y seleccionar bicicleta, recordar selección, ejecutar secuencia FTMS, mostrar progreso, verificar datos y abrir MyWhoosh o permitir entrega manual. Incluye diagnóstico local, cancelación y recuperación de errores. No es un puente BLE, no emula sensores ni registra entrenamientos. No cambia resistencia, potencia objetivo, inclinación ni parámetros de simulación. No utiliza servicios propietarios, backend, cuentas, publicidad, analítica, permisos de Internet ni ejecución persistente en segundo plano.

## 2. Evidencias y límites del diagnóstico

Pruebas realizadas el 8 de diciembre de 2026 con nRF Connect y Bodytone DS25+ (nombre anunciado `DS25+-14F1`):

- La consola mide el pedaleo sin conexión; MyWhoosh inicialmente conecta sin detectar pedaleo.
- La máquina expone FTMS `0x1826`, Indoor Bike Data `0x2AD2` y Control Point `0x2AD9`.
- Después del reposo de la consola se requieren los comandos `00` (Request Control) y `07` (Start or Resume), en ese orden. El usuario comprobó que ambos son necesarios.
- Tras inicializar, desconectar nRF Connect y abrir MyWhoosh, el entrenamiento funcionó más de 20 minutos sin cortes. Cerrar y abrir MyWhoosh no invalidó el funcionamiento; el reposo de la consola sí.
- La telemetría llega en dos notificaciones consecutivas, aproximadamente cada 800 ms por par. Los registros muestran 161–311 W, 63–98 rpm y 23,78–36,68 km/h. Esto demuestra transmisión de datos, no calibración de potencia.
- La resistencia transmitida es siempre cero en la muestra; la frecuencia cardíaca presenta valores sospechosos. No son criterios de éxito ni se usarán como datos clínicos.
- No se ha capturado la secuencia GATT de MyWhoosh. No está demostrado si el problema es una omisión, orden, temporización o comportamiento particular del firmware. No se conocen los efectos de un reinicio quitando las pilas ni si otros dispositivos conservan su estado tras desconexión.

No codificar una MAC, sufijo de nombre ni identificadores personales de una bicicleta en el repositorio. La dirección se almacena localmente como pista de reconexión, no como identidad inmutable.

## 3. Requisitos funcionales

| ID | Requisito | Prioridad |
|---|---|---|
| RF-01 | Detectar disponibilidad BLE, adaptador y permisos; mostrar acciones para habilitarlos. | MVP |
| RF-02 | Escaneo acotado (10 s inicialmente), lista deduplicada con nombre, RSSI y servicio anunciado si está disponible; filtro FTMS por defecto y búsqueda ampliada explícita para máquinas que no anuncian el UUID. No conectar sin selección. | MVP |
| RF-03 | Verificar servicio y características mediante descubrimiento GATT; seleccionar y recordar bicicleta, permitir olvidarla y volver a buscar. Si cambia dirección o no aparece, pedir selección, no adivinar por nombre. | MVP |
| RF-04 | Botón «Inicializar» y, si hay aplicación de destino, «Inicializar y abrir MyWhoosh». Impedir ejecuciones simultáneas. | MVP |
| RF-05 | Ejecutar suscripciones, Request Control y Start or Resume en orden, esperando resultados GATT y respuestas FTMS. | MVP |
| RF-06 | Verificar recepción de telemetría posterior al Start y mostrar potencia/cadencia/velocidad si existen, diferenciando ausente de cero. | MVP |
| RF-07 | Desconectar y cerrar GATT antes de abrir la aplicación deportiva. No enviar Stop, Pause, Reset ni cambios de resistencia al finalizar. | MVP |
| RF-08 | Mostrar errores por etapa, ofrecer reintento explícito y cancelación segura. No abrir destino automáticamente si falla inicialización. | MVP |
| RF-09 | Guardar preferencias locales con DataStore: dispositivo, destino, apertura automática y modo diagnóstico. | MVP |
| RF-10 | Log temporal exportable como texto por selector del sistema, con marcas de tiempo, UUID, comandos, respuestas y errores; ocultar MAC y datos personales por defecto. Sin envío automático. | MVP |
| RF-11 | Destino MyWhoosh estable (`com.mywhoosh.whooshgame`) y opción sin destino/entrega manual; admitir destinos adicionales por catálogo verificado o selector de apps de lanzamiento de alcance limitado. | MVP para MyWhoosh/manual; ampliable |
| RF-12 | Compatibilidad explícita por modelo y versión cuando existan pruebas; no etiquetar modelos no probados como compatibles. | MVP |

## 4. Contrato BLE y FTMS

Usar UUID base Bluetooth SIG `0000xxxx-0000-1000-8000-00805f9b34fb`.

| UUID corto | Elemento | Uso |
|---|---|---|
| 1826 | Fitness Machine Service | Descubrir servicio |
| 2ACC | Fitness Machine Feature | Lectura opcional de capacidades |
| 2AD2 | Indoor Bike Data | NOTIFY |
| 2AD9 | Fitness Machine Control Point | WRITE con respuesta e INDICATE |
| 2ADA | Fitness Machine Status | Opcional; no necesario para el MVP |
| 2902 | CCCD | Configurar suscripciones |

### 4.1 Secuencia obligatoria

1. Solicitar permisos; comprobar Bluetooth; pedir al usuario despertar la consola y cerrar otras apps que la usen.
2. Escanear/seleccionar dispositivo y detener escaneo. Conectar GATT LE (`autoConnect=false`). Esperar `STATE_CONNECTED` con estado satisfactorio.
3. Descubrir servicios y verificar `1826`, propiedades de `2AD9` y `2AD2`, y ambos CCCD. Leer `2ACC` si está disponible, sin bloquear innecesariamente si la lectura opcional falla de forma recuperable.
4. Habilitar indicaciones de `2AD9`: `setCharacteristicNotification(true)` y escribir CCCD `02 00`. Esperar confirmación del descriptor.
5. Habilitar notificaciones de `2AD2`: `setCharacteristicNotification(true)` y escribir CCCD `01 00`. Esperar confirmación del descriptor.
6. Escribir un byte `00` en `2AD9` usando `WRITE_TYPE_DEFAULT`; esperar escritura GATT y la indicación FTMS `80 00 01`.
7. Solo después de éxito de Request Control, escribir un byte `07`; esperar escritura y la indicación `80 07 01`.
8. Validar datos recibidos después de Start, con parser y ensamblador; pedir pedalear suavemente si faltan datos positivos. No requerir HR ni resistencia.
9. Desconectar, esperar evento de desconexión con límite temporal, cerrar GATT y limpiar escaneo, colas, callbacks y timers. Abrir destino únicamente tras liberar la conexión y mientras la UI esté activa. Si no puede verificarse liberación normal, mostrar aviso y ofrecer apertura manual tras cerrar recursos.

Las respuestas `80 <opcode> <result>` deben corresponder al comando pendiente. `01` éxito, `02` no soportado, `03` parámetro inválido, `04` operación fallida, `05` control no permitido. No confundir éxito de escritura ATT con aceptación FTMS. Capturar indicaciones que lleguen antes del callback de escritura sin perderlas; avanzar únicamente cuando se cumplan ambas condiciones. Respuestas ajenas, obsoletas o truncadas no completan una operación. No enviar los textos ASCII «00»/«07» ni escribir en `FFF1`.

### 4.2 Operaciones GATT

Una sola operación GATT en vuelo por sesión, serializada; asociar callbacks a sesión activa, UUID y tipo. Gestionar resultado inmediato de inicio (boolean/status) y callback posterior. Una indicación FTMS es independiente de la cola de escritura. Cancelar invalidando sesión, ignorar callbacks tardíos y cerrar GATT exactamente una vez. Usar transporte LE; no forzar bonding ni usar APIs ocultas como `refresh()`. No solicitar MTU grande como condición previa: reproducir primero el flujo probado.

API 33+: variantes seguras de `writeCharacteristic(characteristic, bytes, WRITE_TYPE_DEFAULT)`, `writeDescriptor(descriptor, bytes)` y callbacks que reciben `byte[]`. API anteriores: compatibilidad encapsulada, copias defensivas y supresiones de deprecación localizadas. No asumir que una llamada iniciada con éxito implica callback exitoso.

### 4.3 Parser Indoor Bike Data

Leer flags `uint16` little-endian. Orden estándar de campos: velocidad instantánea si bit 0 = 0 (uint16, 0,01 km/h); velocidad media b1 (uint16); cadencia instantánea b2 y media b3 (uint16, 0,5 rpm); distancia b4 (uint24 metros); resistencia b5 (sint16, resolución 0,1); potencia instantánea b6 y media b7 (sint16 W); energía b8 (uint16 total, uint16/h, uint8/min); HR b9 (uint8); MET b10 (uint8, 0,1); tiempo transcurrido b11 y restante b12 (uint16 segundos). Consultar especificación vigente para bits reservados; no interpretar campos desconocidos sin soporte. Validar longitud antes de cada lectura y tratar tramas truncadas como error de diagnóstico, nunca crash.

Bit 0 (More Data) a 1: faltará la velocidad instantánea en ese fragmento y se espera continuación; a 0: fragmento final con velocidad. Acumular campos presentes de fragmentos consecutivos, con ventana propuesta de 2 s y limpieza al desconectar o expirar. No sustituir campos ausentes por 0. Para duplicados y secuencias incompletas: política explícita y testeada (último campo presente gana dentro del mismo conjunto; descartar conjunto expirado; no mezclar sesiones). No asumir que todos los dispositivos envían exactamente dos fragmentos ni que el formato de flags siempre es 0075/0B00. Aceptar también registros completos en un solo paquete. Los campos opcionales no soportados no bloquean la conexión; distinguir claramente modo de validación general y perfil ciclismo/potencia.

Fixtures reales (anonimizados):

```
75 00 90 00 2B 2C 00 00 00 C6 00
00 0B 7A 0A AA 00 00 00 00 9A 27 06
```

Resultado combinado: 72 rpm; 11307 m; resistencia 0; 198 W; 26,82 km/h; 170 kcal; energía/h y /min 0; HR bruto 154; tiempo 1575 s.

```
75 00 C4 00 76 2C 00 00 00 37 01
00 0B 54 0E AB 00 00 00 00 BA 2F 06
```

Resultado: 98 rpm; 11382 m; 311 W; 36,68 km/h; 171 kcal; HR bruto 186; 1583 s. HR no se mostrará en pantalla principal ni se calificará de fiable; opcionalmente conservar solo bytes en diagnóstico explícito.

### 4.4 Validación y recuperación

Distinguir `Start confirmado`, `Telemetría recibida` y `Pedaleo verificado`. En modo MyWhoosh exigir al menos un registro reciente con potencia positiva y cadencia positiva como evidencia de pedaleo (si faltan, informar, no inventar). Para modo genérico, admitir máquina con capacidades diferentes solo con aviso; no afirmar compatibilidad MyWhoosh sin potencia. Valores cero son legítimos al estar parado. Proponer ventana de 15 s desde Start, ampliable una vez con acción del usuario; si hay datos válidos pero no pedaleo, ofrecer esperar o «Continuar sin verificar» con advertencia explícita. Si Start falla, no permitir tratar la inicialización como éxito.

Timeouts iniciales configurables internamente: escaneo 10 s; conexión 15 s; descubrimiento 10 s; descriptor/escritura 5 s; respuesta FTMS 5 s; desconexión 3 s. No son garantías del protocolo. Si una operación expira, no reutilizar la cola ni reenviar a ciegas: cancelar, cerrar y ofrecer nueva sesión. Un reintento automático de conexión como máximo antes de comandos, solo para fallos transitorios y sin otra aplicación conectada; ningún reintento automático de Start tras respuesta ambigua. Cancelación en cualquier etapa y salida de UI deben liberar recursos; cambios de configuración no deben duplicar sesiones.

## 5. Experiencia de usuario

Pantalla principal: nombre seleccionado o «Seleccionar bicicleta», destino, botón principal, progreso de etapas, mensajes de acción («Despierta la bicicleta», «Pedalea suavemente», «Cierra MyWhoosh/Kinomap antes de reintentar»), tres métricas y estado final. Mostrar «Inicialización completada; conexión liberada» en vez de garantizar conexión de terceros. Opción de abrir manualmente destino. Pantalla de escaneo y ajustes/diagnóstico. Material 3, tema claro/oscuro del sistema, ES/EN, accesibilidad TalkBack, textos en recursos, estados sin depender solo de color. No mostrar logs crudos por defecto.

Flujo de estado: Idle → PermissionRequired/Scanning → Connecting → Discovering → Subscribing → RequestingControl → Starting → Validating → Disconnecting → ReadyToLaunch → Completed. Error y Cancelled siempre pasan por limpieza; una falla al lanzar destino no invalida el resultado FTMS. Eventos de apertura consumidos una vez en la Activity visible; nunca lanzar desde segundo plano ni intentar manipular la app externa.

## 6. Android y arquitectura

- Kotlin, Compose Material 3, ViewModel, coroutines/StateFlow, DataStore Preferences. `minSdk=26`; compile/target SDK y AGP/Kotlin/JDK compatibles y disponibles, elegidos y fijados en Gradle Version Catalog. Propuesta JDK 17 para Gradle si la versión lo admite; no adivinar versiones. Gradle wrapper versionado, Kotlin DSL. `applicationId` provisional `com.example.ftmsinitializer`, sustituir antes de publicación.
- Android 12+ (API 31): `BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT` en runtime; `neverForLocation` si no se deriva ubicación (puede filtrar anuncios de algunos dispositivos). API 26–30: `BLUETOOTH`, `BLUETOOTH_ADMIN`, y ubicación fina para escaneo según sistema, limitadas a API 30; gestionar ubicación del sistema si procede. No `BLUETOOTH_ADVERTISE`, no `QUERY_ALL_PACKAGES`, no `INTERNET` ni permisos de salud. Permisos denegados y revocados gestionados. Solicitar habilitación de Bluetooth con UI oficial, no forzarla.
- Abrir MyWhoosh mediante `PackageManager` e intent de lanzamiento; `<queries>` para paquete conocido (o API 33+ `getLaunchIntentSenderForPackage` donde convenga), sin enumeración indiscriminada. Verificar instalación y manejar `ActivityNotFoundException`/`NameNotFoundException`/fallos de lanzamiento; no descargar automáticamente. Otros paquetes solo tras verificar IDs o con selector de alcance limitado. No necesita compartir conexión ni transferir datos.
- Mantener sesión solo durante interacción en primer plano. ViewModel conserva estado durante rotación; cancelar cuando la app abandona realmente el flujo activo, sin cancelar erróneamente durante diálogos de permisos o recreación. No mantener conexión tras entregar a MyWhoosh. No servicio foreground en MVP.

Estructura sugerida (un módulo app, paquetes con límites claros):

```
app/src/main/java/.../
  ble/        BleScanner, GattTransport, AndroidGattTransport, GattOperationQueue
  ftms/       FtmsUuids, ControlPointCodec, IndoorBikeDataParser, RecordAssembler
  domain/     InitializeBikeUseCase, InitializationState, BikeTelemetry, errors
  data/       PreferencesRepository, DiagnosticLog
  launcher/   TargetApp, TargetAppLauncher
  ui/         MainScreen, ScanScreen, SettingsScreen, InitializationViewModel
app/src/test/       parser, ensamblador, protocolo, máquina de estados, fake transport
app/src/androidTest/  UI y permisos cuando sea viable
```

Separar transporte de lógica para tests JVM sin hardware. Inyección por constructor; no introducir framework DI si no hace falta. Logs en memoria con capacidad limitada (p. ej. 500 eventos), exportación bajo acción explícita. No subir datos; no almacenar historial de salud/entrenamiento. Evitar exponer MAC y HR en logs por defecto; no guardar archivos de diagnóstico automáticamente.

## 7. Pruebas y criterios de aceptación

| ID | Escenario | Resultado esperado |
|---|---|---|
| CA-01 | Arranque con permisos ausentes/Bluetooth apagado | Solicitudes y recuperación correctas, sin crash. |
| CA-02 | Escaneo, selección y nueva apertura | Selección recordada; si no está disponible, permite buscar sin conectar otro dispositivo. |
| CA-03 | Fake GATT con ambos comandos correctos | CCCD indicación y notificación confirmados; `00` antes de `07`, ambos con respuesta FTMS válida. |
| CA-04 | Respuesta de control denegada o timeout | No se envía Start; GATT cerrado, error y reintento. |
| CA-05 | Start rechazado, escritura fallida, desconexión o callback tardío | Sin éxito falso ni apertura automática; limpieza idempotente. |
| CA-06 | Fixtures de este documento | Métricas esperadas, campos ausentes nulos y combinación correcta. |
| CA-07 | Paquete único, truncado, valores cero/negativos, fragmento perdido, duplicado, orden inesperado | Sin crash ni mezcla entre sesiones; parser conserva semántica. |
| CA-08 | Rotación, doble pulsación, cancelar y volver a iniciar | Una sesión activa; recursos liberados; sin eventos de lanzamiento duplicados. |
| CA-09 | MyWhoosh no instalado o no lanzable | Mensaje claro y alternativa manual; resultado FTMS independiente. |
| CA-10 | Bicicleta tras reposo real | Inicializar, verificar pedaleo, desconectar y abrir MyWhoosh; reconoce potencia/cadencia. Repetir al menos tres veces. |
| CA-11 | Uso real de MyWhoosh ≥20 min | Sin cortes observados; cerrar/reabrir y verificar de nuevo; comprobar nuevo reposo. |
| CA-12 | Android objetivo y tableta | Prueba manual en Xiaomi Redmi Note 13 Pro+ 5G (Android 16) y Chuwi HiPad Air (versión Android por confirmar). Validar permisos, instalación y lanzamiento por dispositivo. |
| CA-13 | Offline y privacidad | No red ni telemetría externa; exportación local explícita con anonimización por defecto. |

CA-10–12 requieren dispositivos físicos; no dar por superadas con mocks ni emulador. Si la transferencia falla tras la automatización, comparar con nRF Connect (suscripciones, orden y tiempo de entrega) antes de plantear un puente. Prueba opcional: reinicio de consola quitando pilas, si procede y de forma segura.

## 8. Hitos de implementación

- H01: proyecto compilable, documentación, Gradle wrapper, CI y pantalla base.
- H02: parser, codificador FTMS, ensamblador y tests JVM con fixtures.
- H03: permisos, scanner, selección, persistencia y transporte GATT serializado.
- H04: caso de uso de inicialización completo, estados, timeout, cancelación, fake transport y tests.
- H05: interfaz, lanzamiento MyWhoosh, diagnóstico, traducciones y accesibilidad.
- H06: pruebas físicas, correcciones, registro de compatibilidad y primera release 0.1.0 cuando los criterios se cumplan.

CI GitHub Actions en push/PR: wrapper validado, `./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` en entorno compatible. Publicar APK debug como artefacto de CI si procede. Sin secretos, firma release ni publicación automática. README con instalación, permisos, uso, limitaciones, matriz de pruebas y comandos de compilación. Licencia Apache-2.0 propuesta, con texto oficial y sin inventar titular. Añadir CHANGELOG y AGENTS.md con reglas de proyecto. Mantener las decisiones de publicación y nombre definitivo abiertas.

## 9. Referencias técnicas

- Bluetooth SIG, Fitness Machine Service 1.0.1: https://www.bluetooth.com/specifications/specs/fitness-machine-service-1-0-1/
- Android, permisos Bluetooth: https://developer.android.com/develop/connectivity/bluetooth/bt-permissions
- Android, escaneo BLE: https://developer.android.com/develop/connectivity/bluetooth/ble/find-ble-devices
- Android, BluetoothGatt: https://developer.android.com/reference/android/bluetooth/BluetoothGatt
- Android, PackageManager: https://developer.android.com/reference/android/content/pm/PackageManager
- MyWhoosh en Google Play (ID de paquete): https://play.google.com/store/apps/details?id=com.mywhoosh.whooshgame

Verificar la especificación y documentación vigentes durante la implementación. No confundir los requisitos propuestos con funcionalidades ya desarrolladas.
