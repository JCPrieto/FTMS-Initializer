# Prompt para Codex — FTMS Initializer

Actúa como desarrollador Android senior especializado en BLE/GATT, Kotlin y FTMS. Implementa un MVP funcional de una utilidad Android nativa llamada provisionalmente FTMS Initializer. Lee primero `REQUIREMENTS.md` (documento de requisitos completo, ubicado en la raíz del repositorio) y trátalo como fuente de verdad. Si el repositorio ya tiene código, inspecciónalo, respeta AGENTS.md y las convenciones existentes. Si está vacío, inicializa el proyecto Android. No sobrescribas trabajo ajeno ni hagas commits, pushes, publicaciones o cambios remotos sin solicitud expresa.

## Contexto real y objetivo

En una Bodytone DS25+, MyWhoosh se conecta pero no detecta pedaleo tras despertar la consola. Con nRF Connect comprobamos que, tras suscribirnos a las características FTMS, escribir `00` (Request Control) y `07` (Start or Resume) en `2AD9`, desconectar y abrir MyWhoosh, el pedaleo funciona más de 20 minutos sin cortes. Cerrar y abrir MyWhoosh mantiene el funcionamiento; el reposo de la consola lo pierde. El usuario verificó que ambos comandos son necesarios. No está demostrada la causa interna de MyWhoosh. Implementa una utilidad que reproduzca esa secuencia, sin puente permanente ni cambios de resistencia.

## Requisitos no negociables

- Android Kotlin nativo, Compose Material 3, ViewModel/StateFlow, coroutines y DataStore. minSdk 26; elige compile/target SDK, JDK, AGP y Kotlin compatibles con el entorno disponible y documenta versiones. Gradle wrapper y catálogo de versiones. Idiomas ES/EN.
- Escaneo BLE limitado, selección del usuario, recordatorio local, recuperación si no se encuentra la bicicleta. No hardcodees MAC ni nombre exacto de una unidad. Filtra FTMS, con búsqueda ampliada opcional si no se anuncia el servicio.
- Descubre `1826`; verifica `2AD9` (WRITE + INDICATE) y `2AD2` (NOTIFY). Habilita notificaciones locales y CCCD `2902`: `02 00` para Control Point, `01 00` para Indoor Bike Data. Espera confirmación de ambas.
- Escribe un byte `00` mediante write-with-response y espera escritura correcta e indicación `80 00 01`. Después escribe `07`, espera escritura correcta e indicación `80 07 01`. Correlaciona indicaciones por opcode y sesión incluso si llegan antes del callback de escritura. No envíes Stop/Pause/Reset ni otros comandos al desconectar.
- Implementa una cola de operaciones GATT serializada, timeouts, estados de sesión, cancelación y limpieza idempotente. Usa API de escritura y callbacks moderna para API 33+ y capa de compatibilidad para anteriores. No APIs ocultas, no reintentos ciegos de Start, no bonding forzado, no servicio persistente.
- Parser FTMS little-endian según flags, incluyendo More Data y ensamblado de fragmentos, campos opcionales, control de longitud, valores con signo y limpieza entre sesiones. Añade fixtures del documento y tests para fragmentos incompletos/duplicados y paquete único.
- Verificación de datos posterior al Start: solicita pedalear suavemente; en perfil MyWhoosh espera cadencia y potencia positivas en registro reciente. Cero no es ausencia. Distingue Start confirmado, telemetría recibida y pedaleo verificado; permite continuar sin verificar solo mediante decisión explícita tras Start correcto. No mostrar HR como métrica fiable ni usar resistencia=0 para decidir éxito.
- Libera GATT y detén escaneo antes de abrir aplicación externa. MyWhoosh Android: `com.mywhoosh.whooshgame`. Gestiona visibilidad de paquetes con alcance mínimo y errores de lanzamiento; nunca `QUERY_ALL_PACKAGES`. Incluye modo sin destino/apertura manual. No controles ni modifiques MyWhoosh.
- Gestiona permisos BLE API 31+ y legacy API 26–30, Bluetooth desactivado, falta de hardware, denegación/revocación de permisos, dispositivo ocupado, falta de servicios, timeout, fallos y desconexiones. No permisos de Internet, publicidad, cuentas ni analítica.
- Pantalla simple y accesible con selección, acción de inicialización y apertura, progreso, métricas, estados, cancelación y reintento. Diagnóstico local exportable por acción explícita y anonimizado por defecto. No conserves datos de entrenamiento ni envíes logs.

## Método de trabajo y entregables

1. Inspecciona el entorno (JDK, SDK, Gradle, Git), el repositorio y las instrucciones. Documenta plan corto, decisiones y supuestos. Usa dependencias estables compatibles, sin adivinar versiones ni introducir dependencias innecesarias.
2. Implementa H01–H06 según REQUIREMENTS.md, en incrementos compilables. Prioriza parser y máquina de estados testeables antes de depender de hardware. Mantén separación entre AndroidGattTransport, codecs FTMS y caso de uso, con fake transport para tests JVM.
3. Implementa tests unitarios del parser, ensamblado, orden de comandos, CCCD, respuestas FTMS, timeouts, rechazo, desconexión, callbacks tardíos, cancelación y limpieza. Prueba que no se abre una app cuando falla la inicialización. Tests UI cuando el entorno lo permita.
4. Crea README.md (uso, compilación, permisos, diagnóstico y limitaciones), AGENTS.md, CHANGELOG.md, licencia propuesta Apache-2.0 (sin inventar titular), y `docs/TEST_PLAN.md` con CA-01 a CA-13 y matriz de compatibilidad. Mantén el documento original de requisitos.
5. Configura GitHub Actions para ejecutar `./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` en PR y push. No publiques en Play ni firmes release con credenciales inventadas. Si subes un artefacto en CI, que sea debug y no contenga secretos.
6. Ejecuta realmente las tareas Gradle locales posibles; corrige errores. Si hay limitación de SDK, acceso a red, emulador o hardware, describe exactamente qué falta, qué comandos has ejecutado y qué resultado obtuviste. No declares una prueba como aprobada si no se ejecutó.
7. Deja una versión instalable debug si el entorno lo permite. Documenta ruta del APK y pasos para instalar con adb. Las pruebas físicas con Bodytone y MyWhoosh se harán en el teléfono y tableta del usuario: tres ciclos tras reposo y al menos una sesión real de 20 min, con reconexión posterior. No simules haber probado hardware.

## Definición de terminado

- Proyecto compilable con wrapper, sin APIs ocultas ni credenciales.
- Secuencia FTMS implementada y probada con transporte simulado, incluida entrega segura a app de destino.
- Fixtures reales de REQUIREMENTS.md decodificados exactamente; no crashes con entradas inválidas.
- UI funcional en español e inglés, permisos y recuperación de errores.
- Tests, lint y assembleDebug ejecutados o limitaciones explícitas; README y plan de pruebas físicas completos.
- Resultado final: resumen de archivos/cambios, versiones elegidas, comandos y resultados reales, ubicación de APK si existe, riesgos y pruebas físicas pendientes. La compatibilidad con modelos distintos de la DS25+ es experimental. No afirmar que la aplicación ha resuelto la incidencia hasta que el usuario valide el hardware.

Empieza ahora. No te limites a proponer pseudocódigo ni un plan: implementa el MVP en el repositorio disponible, hasta donde permitan las herramientas, respetando los requisitos anteriores.
