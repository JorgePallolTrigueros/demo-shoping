# demo-shoping

Servicio de carrito de compra con reservas, descuentos por campaña y emisión de facturas. Es la variante que se integra con los servicios de productos y notificaciones.

## Probar en local

Usa un JDK 21 y el wrapper de Gradle. Se compila para Java 17 con Spring Boot 3.5.16. La primera ejecución descarga las dependencias.

En PowerShell, desde la raíz del proyecto, ejecuta las pruebas y arranca la aplicación.

```powershell
.\gradlew.bat clean build
.\gradlew.bat bootRun
```

En Linux o macOS usa `./gradlew clean build` y `./gradlew bootRun`. La [interfaz Swagger](http://127.0.0.1:8081/swagger-ui/index.html) permite probar la API. El contrato de [api.yml](src/main/resources/api.yml) genera automáticamente las interfaces y modelos en `build/generated/openapi/` durante la compilación.

El servidor escucha en `127.0.0.1:8081`. El modo local crea una base H2 independiente en memoria con tres productos ficticios e ignora cualquier `SPRING_DATASOURCE_URL` heredada. Al detener el proceso se pierden los cambios. En este modo las campañas y los envíos a ActiveMQ están desactivados. Usa solo datos de prueba. Los dos carritos del proyecto utilizan el mismo puerto y se ejecutan por separado.

### Compra de ejemplo

```powershell
$carrito = 'http://127.0.0.1:8081/v1/shopping-cart/visitante@example.org'
$datos = '{"products":[{"id":1,"quantity":1},{"id":2,"quantity":2},{"id":3,"quantity":1}]}'
Invoke-RestMethod -Uri $carrito -Method Post -ContentType 'application/json' -Body $datos
Invoke-RestMethod -Uri $carrito
Invoke-RestMethod -Uri "$carrito/buy" -Method Post
```

Un teclado de 60 €, dos ratones de 30 € y una pantalla de 300 € suman **420 €**. El IVA del ejercicio es del 21 % (88,20 €). El total de la factura es **508,20 €**. No se realizan cobros.

## Contrato de la API

| Método | Ruta | Resultado |
| --- | --- | --- |
| GET | `/v1/shopping-cart` | Lista de carritos con importes |
| GET | `/v1/shopping-cart/{userId}` | Carrito o 404 si no existe |
| POST | `/v1/shopping-cart/{userId}` | Sustitución completa de las líneas |
| DELETE | `/v1/shopping-cart/{userId}` | Elimina el carrito y devuelve lo reservado al catálogo |
| POST | `/v1/shopping-cart/{userId}/buy` | Crea una factura y elimina el carrito |

También se admite la base anterior `/v1/shopping-cart/shopping-cart`. Usa de 1 a 100 productos distintos con identificadores válidos y cantidades enteras positivas. Para vaciar un carrito utiliza DELETE. Los datos inválidos y la compra de un carrito inexistente devuelven 400. La falta de existencias devuelve 409 y conserva el estado anterior.

Al guardar se reserva la cantidad solicitada. Al sustituir el carrito se aplica únicamente la diferencia de unidades. La compra consume la reserva, incluso si al reservar se agotó el producto. Las operaciones que cambian el stock bloquean los productos por orden de identificador.

Los descuentos de las campañas activas se suman por producto con un máximo del 100 %. Por ejemplo, 0,15 representa el 15 %. Se redondea el precio unitario descontado a céntimos antes de multiplicar por la cantidad. Si falla la consulta de campañas, la operación se revierte y devuelve 503.

Se suman las líneas con `BigDecimal` y se redondea el IVA a céntimos con `HALF_UP`. La factura y la retirada del carrito se confirman en una sola transacción. Dos compras simultáneas del mismo carrito producen una única factura.

## Perfil externo

Actívalo con `SPRING_PROFILES_ACTIVE=externo` una vez preparada la infraestructura. Proporciona la configuración mediante variables de entorno.

| Variable | Uso |
| --- | --- |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | URL JDBC y credenciales MySQL |
| `SERVICE_KEY` | Clave compartida de servicio para la cabecera `X-Service-Key`, también en las consultas de campañas |
| `CORS_ORIGIN` | Origen autorizado, por defecto `http://localhost:4200` |
| `CAMPAIGN_URL` | URL base de notificaciones, por defecto `http://127.0.0.1:8082` |
| `ACTIVEMQ_URL`, `ACTIVEMQ_USER`, `ACTIVEMQ_PASSWORD` | Conexión con ActiveMQ |

El perfil externo desactiva Swagger y valida el esquema de MySQL sin alterarlo ni cargar productos. Utiliza las tablas `product`, `gallery`, `shopping_cart`, `product_shopping_cart`, `invoice` e `invoice_product`. Para adaptar la versión original, revisa que `product.price` sea DOUBLE, `product.category_id` sea VARCHAR(255) y `product.quantity` sea DECIMAL(38,2). Si falta la nueva columna de producto en las líneas de factura, aplica la siguiente migración una sola vez tras hacer una copia de seguridad.

```sql
ALTER TABLE invoice_product ADD COLUMN product_id BIGINT NULL;
```

El identificador de línea es autoincremental. Las facturas antiguas pueden conservar `product_id` nulo cuando se desconoce el producto original. Cada factura nueva guarda el identificador real del producto.

La clave de servicio pertenece al backend. No la guardes en el repositorio ni en el navegador. El servicio confía en que el sistema que lo invoca autorice cada `userId`. Para exponerlo a usuarios finales hace falta autenticar y comprobar la titularidad en ese sistema. Usa un canal privado y cifrado para las conexiones externas.

Se consulta `GET /v1/notification/campaign/{userId}`. Para las notificaciones usa como identificador una dirección de prueba. Tras confirmar la compra se envía la factura JSON como mensaje de texto a `demo.queue`. Si el envío falla, la factura permanece guardada y se registra su identificador para revisión. El ejercicio carece de una cola persistente de reintentos y las reservas se mantienen hasta sustituir, borrar o comprar el carrito.

## Pruebas

`clean build` ejecuta pruebas aisladas de JPA, MockMvc, seguridad y compras simultáneas en memoria. Las campañas de prueba y el emisor JMS están simulados. También se comprueba que una transacción revertida no emita ninguna factura. El perfil externo necesita verificación adicional con un entorno de integración dedicado.
