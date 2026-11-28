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

## Frontend con Docker (sin Vercel)

```bash
VITE_API_URL=https://api.sportsync.com docker compose --profile prod up -d --build frontend-prod
```

Queda en el puerto 8081 (nginx). `VITE_API_URL` se fija al construir la imagen.

## Limitación conocida

El WebSocket acepta cualquier origen y no está autenticado (T-06). Hasta entonces, el chat no debe considerarse seguro.
