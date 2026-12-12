# Cambios

## 0.1.1 en desarrollo

- Tras confirmar ambas suscripciones, la app espera 500 ms antes de solicitar el control y admite hasta 10 s para recibir la respuesta. Sigue exigiendo `80 00 01` antes de enviar Start.
- El diagnóstico distingue la espera de la respuesta FTMS y las indicaciones descartadas. Cancelar la búsqueda al seleccionar una bicicleta ya no se registra como fallo `-1`.

## 0.1.0

- Escaneo BLE con filtro FTMS y búsqueda ampliada, selección local y recuperación cuando cambia la dirección.
- Inicialización mediante Request Control y Start or Resume con confirmaciones GATT y FTMS y validación de telemetría posterior.
- Pantallas en español e inglés, entrega a MyWhoosh o manual y exportación explícita de diagnóstico anonimizado.
- Pruebas JVM, pruebas instrumentadas y CI de compilación. La validación con bicicleta y la primera publicación quedan pendientes.
