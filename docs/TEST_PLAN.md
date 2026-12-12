# Plan de pruebas de FTMS Initializer

Las pruebas JVM usan un transporte que registra todas las operaciones y permite controlar callbacks e indicaciones. Las pruebas instrumentadas cubren la interfaz sin bicicleta.

| Criterio | Ejecución o procedimiento |
| --- | --- |
| CA-01 | Abrir con permisos revocados. Denegar, conceder desde la pantalla y recuperar desde Ajustes tras denegación permanente. Desactivar Bluetooth y verificar el diálogo oficial. En API 26–30, apagar y activar ubicación. |
| CA-02 | Buscar FTMS, ampliar la búsqueda y elegir una bicicleta. Cerrar y volver a abrir. Apagar la bicicleta o cambiar la dirección y comprobar que pide seleccionar de nuevo. Olvidar y confirmar que desaparece. |
| CA-03 | En JVM, verificar CCCD 02 00 y 01 00, orden 00/07, UUID de callbacks y respuesta anterior a escritura. |
| CA-04 | En JVM, simular control denegado, respuesta truncada y expiración de descriptor. Confirmar cierre y ausencia de Start. |
| CA-05 | En JVM, simular Start rechazado, escritura rechazada o fallida, desconexión, timeout de desconexión y eventos tardíos. Confirmar cierre y restricciones de apertura. |
| CA-06 | En JVM, decodificar ambos pares anonimizados de la especificación y comparar todos los campos. |
| CA-07 | En JVM, comprobar paquete único, máscara reservada, truncamiento, cero, signo, duplicados, expiración y reinicio del ensamblador. |
| CA-08 | En JVM, cancelar antes de Start, entregar callback tardío y repetir con otra sesión. En Android, recrear la Activity. Con la bicicleta, rotar durante la inicialización, pulsar dos veces, cancelar, iniciar de nuevo y comprobar una sola apertura. |
| CA-09 | En un dispositivo sin MyWhoosh o con el paquete inhabilitado, comprobar el aviso y la entrega manual. Provocar un fallo de lanzamiento después del cierre y conservar el resultado FTMS. |
| CA-10 | En cada equipo, completar tres ciclos tras reposo real de la consola. Verificar potencia y cadencia en MyWhoosh tras la entrega. Pendiente. |
| CA-11 | Con la Bodytone, entrenar al menos 20 minutos con MyWhoosh y comprobar cortes. Cerrar, reabrir, comprobar datos y repetir después de que la consola entre en reposo. Pendiente. |
| CA-12 | Instalar en Xiaomi Redmi Note 13 Pro+ 5G (Android 16) y Chuwi HiPad Air (Android 11, API 30). Completar permisos, arranque y lanzamiento en ambos. |
| CA-13 | Revisar permisos del APK. Con la red desactivada y Bluetooth activo, inicializar y exportar el log localmente. Inspeccionar que no contenga direcciones, nombres ni bytes de frecuencia cardíaca. |

## Regresión de Request Control en 0.1.1

Con transporte simulado, comprobar que no se escribe durante los 500 ms posteriores al segundo CCCD. Una respuesta válida 6 s después de la escritura debe permitir un único Start. Sin respuesta, a los 10 s debe cerrarse la sesión sin Start. Cancelar durante la pausa debe cerrar sin enviar comandos.

Prueba física pendiente con la consola recién despertada. Activar el diagnóstico y seleccionar la bicicleta durante la búsqueda. Comprobar que la cancelación no genera `Scan failed status=-1`. Inicializar y verificar `80 00 01` antes de `07`, seguido de `80 07 01` y telemetría. Si vuelve a expirar, revisar si aparecen indicaciones descartadas y comparar la secuencia con nRF Connect en una conexión independiente.

## Resultados del 8 de diciembre de 2026

Se ejecutó con JDK 21 `./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:connectedDebugAndroidTest`. Gradle terminó con `BUILD SUCCESSFUL`.

| Comprobación | Resultado |
| --- | --- |
| JVM | 19 pruebas superadas. Incluyen los dos registros anonimizados, validación posterior al arranque y cierre GATT con transporte simulado. |
| Lint | 0 errores y 21 advertencias sobre versiones disponibles, colores sin uso y una etiqueta redundante. |
| APK debug | Firma de depuración verificada con `apksigner`. `aapt2` confirmó los permisos BLE por versión de Android y la ausencia del permiso de Internet. |
| Instrumentación USB | 2 pruebas superadas en la Chuwi HiPad Air con Android 11 (API 30). Se abrió la pantalla de búsqueda sin iniciar GATT y se conservó la navegación a Ajustes durante la recreación de la Activity. |
| Comprobaciones USB del APK final | Instalación y arranque correctos. La app detectó MyWhoosh. El diálogo de Android permitió denegar y conceder el permiso de ubicación. El escaneo FTMS terminó por tiempo y la búsqueda ampliada se detuvo mediante el botón. El destino manual persistió al reiniciar el proceso y se restauró la selección de MyWhoosh al terminar. |

### Xiaomi Redmi Note 13 Pro+ 5G con Android 16 (API 36)

La instalación por ADB, incluida la de `:app:connectedDebugAndroidTest`, devolvió `INSTALL_FAILED_USER_RESTRICTED`. El instalador de Android aceptó el mismo APK de depuración al abrirlo desde Descargas. Se verificaron el arranque, la detección de MyWhoosh y la denegación y posterior concesión del permiso de dispositivos cercanos. El escaneo FTMS terminó por tiempo sin error de plataforma y la búsqueda ampliada se detuvo mediante el botón. Las comprobaciones de escaneo no incluyeron una conexión GATT. El instalador interactivo abrió el APK de instrumentación, pero Play Protect solicitó enviarlo a Google para analizarlo. Se canceló esa instalación y las dos pruebas Compose quedan pendientes en el Xiaomi.

Quedan por ejecutar los casos con Bluetooth y ubicación del sistema desactivados, las operaciones GATT de API 33+ con bicicleta y la conexión de API 37 en un equipo compatible. La prueba de MyWhoosh ausente y la exportación offline completa también quedan pendientes.

## Compatibilidad física

| Android | Bicicleta | Evidencia |
| --- | --- | --- |
| Chuwi HiPad Air · Android 11 (API 30) | Bodytone DS25+ | Instalación, arranque, permisos y escaneo verificados. MyWhoosh visible. Inicialización GATT y entrega con bicicleta pendientes. |
| Xiaomi Redmi Note 13 Pro+ 5G · Android 16 (API 36) | Bodytone DS25+ | Instalación, arranque, permiso de dispositivos cercanos y escaneo verificados. MyWhoosh visible. Inicialización GATT y entrega con bicicleta pendientes. |
| Otros modelos | FTMS genérico | Experimental. |

Anota versión de la app, versión de Android y de MyWhoosh, modelo de bicicleta, reposo de la consola, resultado de cada ciclo y duración de la sesión. Evita anotar el identificador de unidad. Si la entrega falla, exporta el diagnóstico y compara suscripciones, orden y tiempo de entrega con nRF Connect. Repite la validación completa antes de decidir una primera publicación.
