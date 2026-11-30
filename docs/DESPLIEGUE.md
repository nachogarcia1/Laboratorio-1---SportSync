# Despliegue

El frontend y el backend se despliegan por separado y se conectan por variables de entorno.

## Frontend (Vercel)

1. Importá el repositorio en Vercel con **Root Directory** = `frontend` (Framework: Vite).
2. Cargá estas variables en el proyecto (se leen al construir, no en tiempo de ejecución):

   | Variable | Valor |
   |---|---|
   | `VITE_API_URL` | URL pública del backend, sin barra final (ej. `https://api.sportsync.com`) |
   | `VITE_WS_URL` | Opcional. Si falta se deriva de `VITE_API_URL` (`https` → `wss`) |
   | `VITE_GOOGLE_CLIENT_ID` | Client ID de Google OAuth |

3. `frontend/vercel.json` ya redirige todas las rutas a `index.html` (la app usa `BrowserRouter`). Sin eso, recargar `/admin` da 404.
4. Si cambiás una variable hay que volver a desplegar: Vite la incorpora al JavaScript al construir.

## Backend

Variables obligatorias o relevantes fuera del perfil `dev` (detalle en `backend/.env.example`):

| Variable | Para qué |
|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Conexión a PostgreSQL con PostGIS |
| `JWT_SECRET` | Mínimo 32 caracteres. Sin él la app no arranca |
| `CORS_ORIGINS` | URL del frontend (ej. `https://sportsync.vercel.app`), separadas por coma, sin barra final. **Sin esto el navegador bloquea todas las llamadas** |
| `FRONTEND_URL` | A dónde vuelve el usuario tras pagar |
| `MAIL_*`, `GOOGLE_OAUTH_CLIENT_ID`, `MP_*` | Email, Google y Mercado Pago |

No actives el perfil `dev` en producción: habilita el pago simulado y el log del código de verificación.

Antes del primer arranque en una base **nueva**, aplicá la migración 10 (ver `db/migrations/README.md`).

## Backend en Render (base + backend en el mismo lugar)

Render corre el backend con `backend/Dockerfile` y ofrece Postgres con PostGIS. Plan gratuito: el backend se
duerme tras ~15 min sin tráfico (el primer pedido tarda ~1 min) y la base gratuita **expira a los 30 días**.

1. **Base:** *New → PostgreSQL* (región cercana, ej. Oregon). Anotá, de la pestaña *Info*, el **Internal Database URL**
   (`postgresql://usuario:clave@host/db`), y por separado el host, el nombre de la base, el usuario y la clave.
2. **Backend:** *New → Web Service* → el repositorio → **Root Directory** `backend`, **Runtime** Docker, misma región que la base.
3. **Variables del backend** (en *Environment*):

   | Variable | Valor |
   |---|---|
   | `DB_URL` | `jdbc:postgresql://<host>:5432/<base>` (formato JDBC: no pegues la URL `postgresql://` tal cual) |
   | `DB_USERNAME`, `DB_PASSWORD` | Los de la base |
   | `JWT_SECRET` | Generalo con `openssl rand -base64 48` |
   | `CORS_ORIGINS` | La URL de Vercel (ej. `https://laboratorio-1-sport-sync.vercel.app`), sin barra final |
   | `FRONTEND_URL` | La misma URL de Vercel |
   | `MAIL_*` | Los datos de tu proveedor de email (sin esto no se pueden verificar cuentas) |
   | `GOOGLE_OAUTH_CLIENT_ID` | Solo si usás login con Google |

   No definas `SPRING_PROFILES_ACTIVE`. Render ya define `PORT` y el backend lo usa.
4. **Primer arranque:** Hibernate crea las tablas y `schema.sql` activa PostGIS. Si falla con
   `permission denied to create extension "postgis"`, abrí una consola a la base y ejecutá `CREATE EXTENSION postgis;` una vez.
5. **Migración 10 (obligatoria en una base nueva):** necesita `psql` y la **External Database URL** de Render:
   ```bash
   docker run --rm -i postgis/postgis:16-3.4 psql "<External Database URL>" -v ON_ERROR_STOP=1 \
     < db/migrations/2026-11-28_10_reserva_sin_solapamiento.sql
   ```
   Sin esto el backend arranca, pero loguea un ERROR y pueden crearse reservas duplicadas.
6. **Administrador:** no hay uno de arranque. Registrá una cuenta desde la app, verificala y convertila:
   ```bash
   docker run --rm postgis/postgis:16-3.4 psql "<External Database URL>" \
     -c "UPDATE usuario SET rol='ADMIN' WHERE email='tu@email.com';"
   ```
7. **Comprobá:** abrí `https://<tu-backend>.onrender.com/sedes`: debe devolver `[]`.
8. Con esa URL, cargá `VITE_API_URL` en Vercel y desplegá el frontend.

Sin `MP_ACCESS_TOKEN` solo se puede pagar con tarjeta (pasarela simulada). El pago simulado de Mercado Pago existe solo con el perfil `dev`.

## Frontend con Docker (sin Vercel)

```bash
VITE_API_URL=https://api.sportsync.com docker compose --profile prod up -d --build frontend-prod
```

Queda en el puerto 8081 (nginx). `VITE_API_URL` se fija al construir la imagen.

## Probar Mercado Pago de verdad (checkout real, credenciales de prueba)

1. En https://www.mercadopago.com.ar/developers creá una aplicación y copiá el **Access Token de prueba** (`TEST-...`).
   Creá también una cuenta de prueba **compradora** (usuarios de prueba) para pagar.
2. En Render cargá `MP_ACCESS_TOKEN` y `MP_WEBHOOK_URL` = `https://<tu-backend>.onrender.com/pagos/webhook`.
   Dejá `MP_WEBHOOK_SECRET` vacío en la primera prueba.
3. En el panel de MP (Webhooks) registrá esa misma URL con el evento *Pagos*.
4. En la app reservá un turno y elegí **Mercado Pago**. Pagá con la cuenta compradora de prueba o con una tarjeta de prueba.
5. Esperado: volvés a `/pago/resultado`, la reserva queda `ACTIVA` y en el log de Render no hay errores de MP.
6. Probá también un pago rechazado (tarjeta de prueba con el titular `OTHE`): la reserva debe quedar `CANCELADA`.
7. Si todo anda, mirá en el log si las notificaciones llegan con `x-signature`; recién entonces cargá `MP_WEBHOOK_SECRET`.
   Si las notificaciones no llevaran firma y la clave está cargada, el webhook las rechaza con 401 (la vuelta al
   sitio sigue confirmando el pago por `/pagos/confirmar`).

### Membresía de socio con Mercado Pago

En el perfil, *Hacerme Socio* → **Pagar con Mercado Pago** abre el checkout por la cuota (propiedad `sportsync.socio.cuota`, $5.000 por
defecto). La membresía se activa solo con el pago aprobado, por la vuelta al sitio (`/pago/membresia`) o por el
webhook, que es el mismo `/pagos/webhook` de las reservas (la referencia del pago empieza con `M-`).
Esa vuelta funciona igual si no llega el webhook: busca el pago en Mercado Pago por su referencia.

## Seguridad del chat y del webhook de pagos

- El WebSocket (`/ws`) solo acepta los orígenes de `CORS_ORIGINS` y exige el JWT en el frame `CONNECT`.
  Un usuario solo puede suscribirse a su propia conversación; `/topic/chat/admin` y responder son solo para ADMIN.
- Webhook de Mercado Pago (`/pagos/webhook`): el estado del pago siempre se consulta a la API de MP, nunca se
  toma de la notificación. Si definís `MP_WEBHOOK_SECRET` (panel de MP → Webhooks → clave secreta), además se
  exige la firma `x-signature` y las notificaciones sin firma válida reciben 401.

## CI y despliegue continuo

- **CI** (`.github/workflows/ci.yml`): en cada PR y en cada push a `main` corre los tests del backend
  (con un Postgres/PostGIS de servicio) y el build del frontend. El lint del frontend se ejecuta pero
  no bloquea todavía (hay errores de ESLint previos).
- **CD**: Render y Vercel redespliegan solos cuando se mergea a `main`. Cambiar una variable de entorno
  **no** dispara un build en Vercel: hay que hacer Redeploy (las `VITE_*` se fijan al compilar). En Render
  el redeploy es automático al guardar.
- Para que un PR con tests rojos no se pueda mergear: GitHub → Settings → Branches → regla de `main` →
  *Require status checks to pass* → elegir `Backend (tests)` y `Frontend (build)`.
- Opcional: en Render → Settings → *Auto-Deploy* = **After CI Checks Pass**.
