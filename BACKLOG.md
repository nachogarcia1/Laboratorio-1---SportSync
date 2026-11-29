# SportSync: backlog para el final

Este backlog se basa en el **mail del profesor** (requisitos para el final). Se hace **exactamente lo que pide, ni más ni menos**: todo lo que el mail no pide queda fuera de alcance. El relevamiento técnico anterior y los tickets de calidad que ya no se persiguen quedan en el historial de git.

---

# Qué pide el mail

**Mejoras para el final**
1. Poder visualizar los extras en las reservas que hice.
2. Mostrar bien la información de las membresías expiradas.
3. Los emails de promociones siguen llegando aunque estén deshabilitados.
4. Revisar que el límite de 2 reservas máximo sea solo para activas y no cuente las expiradas/canceladas.

**Mejoras de UI**
5. No permitir crear canchas con horario de cierre antes del horario de apertura.
6. No tener que recargar para ver canchas/sedes creadas.

**Casos de uso para el final**
7. Integración con Mercado Pago para los pagos de las reservas **y las membresías**.
8. Deploy de backend, frontend y base de datos.
9. Socios que puedan reservar muchas canchas para un evento (por ejemplo, todas las canchas de una sede el domingo).
10. Login con Google.

**Para la presentación**
11. Presentación no técnica: de qué consiste la app, comparación con otras apps similares y en qué se diferencia, y demo de los casos de uso (con historias).
12. Presentación técnica: arquitectura, tecnologías y justificación de decisiones.
13. Base de datos con información real.
14. Todos los casos de uso funcionando; si algo está incompleto es preferible presentarse en la siguiente fecha.

---

# Flujo de trabajo (GitHub Flow)

Regla general: **un ticket = una rama = un PR**. Este flujo se aplica a todos los tickets, incluido T-00. T-00 lo formaliza en el repo.

1. `main` siempre está estable y desplegable. No se commitea ni se pushea directo a `main`.
2. Antes de empezar un ticket: `git switch main && git pull --ff-only`, y luego `git switch -c <tipo>/T-XX-slug`.
   - Tipos: `feat`, `fix`, `chore`, `docs`, `test`, `refactor`, `ci`.
   - Ejemplos: `chore/T-00-workflow`, `fix/T-03-idor-reservas`, `feat/T-10-recordatorios`.
3. Commits pequeños y atómicos, con Conventional Commits y el id del ticket: `fix(reservas): validar dueño en cancelar [T-03]`. El repo ya usa el prefijo `fix:`, así que la convención es continuidad.
4. Push de la rama al remoto (`git push -u origin <rama>`) apenas haya un primer commit, para tener trazabilidad. Prohibido `--force` sobre `main`. En ramas propias solo `--force-with-lease`.
5. Abrir un PR contra `main` (puede ser borrador) con la plantilla: ticket, qué cambia, cómo se probó y checklist de criterios de aceptación.
6. Merge solo con revisión y checks en verde (cuando exista T-16). Estrategia de merge: **squash**, con el mensaje final con el id del ticket, y se borra la rama.
7. Después del merge: `git switch main && git pull --ff-only`, y recién entonces se arranca el siguiente ticket.
8. Los tickets con dependencias solo arrancan cuando sus dependencias ya están mergeadas en `main`. No se apilan ramas sobre ramas sin mergear.

---

# Estado

## Hecho (mergeado a `main`)
| Ticket | Qué |
|---|---|
| T-00 | Flujo de trabajo (GitHub Flow) |
| T-01 | Control de concurrencia en reservas (restricción de exclusión) |
| T-02 | Expiración de reservas `PENDIENTE_PAGO` |
| T-03 / T-04 | Autorización por dueño y huecos de autorización cerrados |
| T-05 | Secretos y configuración segura |
| T-06 | WebSocket autenticado y firma del webhook de Mercado Pago |
| T-13 | Migraciones SQL ordenadas (sin Flyway) |
| T-15 | Frontend configurable por entorno |
| T-16 | CI con GitHub Actions |
| T-24 | Se elimina `POST /reservas` directo |
| T-25 | Chat: el admin responde desde el panel |
| T-26 | Despliegue en Render y Vercel |
| punto 10 | Login con Google (probado en el despliegue) |

## En curso
- **T-27** Validar Mercado Pago real. El código está endurecido y la rama está pusheada, pero **no se pudo ver un cobro real** (las cuentas de prueba no permiten iniciar sesión en el checkout y la API responde `Unauthorized use of live credentials`). Conviene consultarlo por mail al profesor.

## Descartado
- **T-08** base no relacional (MongoDB): se descarta para terminar antes; todo queda en PostgreSQL.

### T-27 Validar la integración real con Mercado Pago
- **Objetivo:** que el pago con Mercado Pago (Checkout Pro, no la tarjeta simulada) funcione de punta a punta en el entorno desplegado.
- **Área:** Backend / Infra.
- **Criterios de aceptación:**
  - Revisión del código contra la documentación de MP, con correcciones: monto redondeado a 2 decimales, preferencia que vence junto con la reserva pendiente, vuelta automática solo con frontend `https`, validación del monto aprobado, y notificaciones repetidas o atrasadas que no deshacen un estado final (con tests de las reglas).
  - Las fallas transitorias al consultar a MP devuelven error para que MP reintente; la notificación de prueba del panel (id inexistente) se ignora.
  - Prueba manual en Render con credenciales de prueba y un comprador de prueba: la reserva pasa de `PENDIENTE_PAGO` a `ACTIVA` por el webhook y por la vuelta al sitio, y un pago rechazado la cancela (ver `docs/DESPLIEGUE.md`).
  - Se confirma si las notificaciones configuradas con `notification_url` llevan `x-signature` antes de activar `MP_WEBHOOK_SECRET`.
- **Dependencias:** T-06, T-26.

---

# Tickets pendientes (en este orden)

## Bugs y mejoras (puntos 1 a 6 del mail)

### T-29 El límite de reservas cuenta solo las vigentes (punto 4)
- **Problema:** `ReservaService` cuenta todas las reservas `ACTIVA` del usuario sin mirar la fecha. No existe un estado "finalizada", así que las reservas pasadas siguen ocupando el cupo.
- **Área:** Backend.
- **Criterios de aceptación:**
  - Solo cuentan las reservas `ACTIVA` cuyo turno todavía no terminó. Las canceladas, las vencidas, las pendientes de pago y las pasadas no cuentan (el mail pide que el límite sea solo para activas).
  - El mensaje de error aclara cuántas reservas vigentes tiene el usuario.
  - Tests: usuario con reservas pasadas y canceladas puede reservar; con el límite de vigentes alcanzado, no.
- **Dependencias:** ninguna.

### T-30 Los emails de promociones respetan la preferencia (punto 3)
- **Problema:** el mail dice que siguen llegando con la opción deshabilitada. En el código el job filtra por `recibirPromociones` y el perfil guarda y carga el valor, así que **primero hay que reproducirlo**.
- **Área:** Backend / Frontend.
- **Criterios de aceptación:**
  - Se reproduce el caso con un test (usuario con el flag en `false` no recibe nada) y se corrige la causa real.
  - Se revisa de punta a punta: guardar la preferencia, que persista, y que el recordatorio y las promociones usen cada uno su propio flag.
  - Se revisa que ningún otro camino que envía promociones salte el filtro.
- **Dependencias:** ninguna.

### T-31 Ver los extras en "Mis reservas" (punto 1)
- **Área:** Backend / Frontend.
- **Criterios de aceptación:**
  - Cada reserva de "Mis reservas" muestra sus extras (nombre y cantidad) y la iluminación si la tiene.
  - El detalle de precio coincide con el total que se cobró.
  - La respuesta del backend incluye los extras sin consultas extra por reserva (sin N+1).
- **Dependencias:** ninguna.

### T-32 Membresías expiradas (punto 2)
- **Problema:** el perfil solo muestra "Válida hasta…". Una membresía vencida nunca deja de ser socio, y no se muestra su estado.
- **Área:** Backend / Frontend.
- **Criterios de aceptación:**
  - Un job diario pasa a `NO_SOCIO` a quien tiene la membresía vencida y la marca como expirada.
  - El perfil muestra claramente "Membresía vencida el DD/MM/AAAA" con la opción de renovarla, y los beneficios dejan de aplicarse.
  - El panel de admin muestra el estado (vigente / vencida) y la fecha de vencimiento.
  - Tests del job con el reloj fijo.
- **Dependencias:** ninguna.

### T-33 Validar el horario de las canchas (punto 5)
- **Área:** Backend / Frontend.
- **Criterios de aceptación:**
  - El formulario no deja guardar una cancha con cierre menor o igual a la apertura, y muestra el motivo.
  - El backend lo valida también y responde 400 (crear y editar).
  - Tests de los dos casos.
- **Dependencias:** ninguna.

### T-34 Ver sedes y canchas creadas sin recargar (punto 6)
- **Área:** Frontend.
- **Criterios de aceptación:**
  - Al crear, editar o borrar una sede o una cancha, la lista del admin se actualiza sola.
  - Las pantallas de usuario (sedes, buscar canchas) muestran lo nuevo al volver a entrar, sin recargar el navegador.
- **Dependencias:** ninguna.

## Casos de uso (puntos 7 y 9 del mail)

### T-35 Reservas en bloque para socios: evento (punto 9)
- **Objetivo:** que un socio reserve varias canchas de una sede para el mismo día y horario (por ejemplo, todas las canchas de una sede el domingo).
- **Área:** Backend / Frontend.
- **Decisiones a confirmar antes de empezar:** tope de canchas por evento, si el pago es uno solo para todo el bloque, y si el límite de reservas vigentes aplica a los eventos. Si el profesor no lo aclara, se propone: solo socios, un pago para todo el bloque y los eventos no cuentan contra el límite.
- **Criterios de aceptación:**
  - Solo los socios ven y usan esta opción. Un no socio recibe 403.
  - El socio elige sede, fecha y franja, y selecciona canchas (o "todas"). El sistema muestra cuáles están libres.
  - La reserva es **todo o nada**: si una cancha ya está ocupada, no se crea ninguna y se informa cuál.
  - Se paga una vez por el total, con el descuento de socio. Las reservas del bloque quedan agrupadas.
  - Se puede cancelar el evento completo.
  - Sin conflictos por pedidos simultáneos (se apoya en la restricción de la base).
  - Tests de concurrencia y de todo o nada.
- **Dependencias:** T-29.

### T-36 Mercado Pago también en las membresías (punto 7)
- **Problema:** hoy la membresía se paga solo con la tarjeta simulada.
- **Área:** Backend / Frontend.
- **Criterios de aceptación:**
  - Al hacerse socio se puede pagar con Mercado Pago (preferencia, vuelta al sitio y webhook), con la misma máquina de estados que las reservas.
  - La membresía se activa solo con el pago aprobado, y el pago queda registrado.
  - Se reutiliza el código de T-27 sin duplicarlo.
- **Dependencias:** T-27, T-32.

## Cierre y presentación (puntos 8, 11, 12, 13 y 14)

### T-37 Base de datos con información real (punto 13)
- **Área:** Datos.
- **Criterios de aceptación:**
  - Un script de datos con sedes reales de Buenos Aires (con dirección y coordenadas reales), canchas, horarios, precios, equipamiento y algunas reservas y críticas.
  - Se carga en la base local y en la de Render, y está documentado cómo repetirlo.
  - Hay cuentas de demostración: admin, socio y no socio.
- **Dependencias:** ninguna.

### T-38 Cierre del despliegue (punto 8)
- **Área:** Infra.
- **Criterios de aceptación:**
  - Cuenta admin creada en el despliegue y los casos de uso probados ahí.
  - Evitar que el backend gratuito se duerma durante la demo (ping externo) y avisar del vencimiento de la base gratuita.
  - Recordatorios y promociones con la zona horaria de Argentina, y el email de verificación funcionando.
  - `docs/DESPLIEGUE.md` y el README actualizados (sin mencionar la base no relacional).
- **Dependencias:** ninguna.

### T-39 Material de la presentación (puntos 11, 12 y 14)
- **Área:** Docs.
- **Criterios de aceptación:**
  - Guion de la presentación no técnica: de qué trata la app, comparación con otras apps similares y diferencias.
  - Guion de la demo narrada con historias (por ejemplo "Juan quiere jugar al fútbol 5 cerca de su casa"), usando dos usuarios en ventanas distintas.
  - Guion técnico: arquitectura, tecnologías y justificación de decisiones (concurrencia con restricción de exclusión, JWT, WebSocket, PostGIS, expiración de pendientes, etc.).
  - Lista de verificación de que todos los casos de uso funcionan, antes de la fecha.
- **Dependencias:** todos los anteriores.

---

# Fuera de alcance (el mail no lo pide)
T-07 manejo global de errores, T-09 disponibilidad en tiempo real, T-10 recordatorios nuevos (los existentes se revisan en T-30 y T-38), T-12 stock de equipamiento, T-14 Docker Compose robusto, T-17 hooks de git, T-18 y T-19 tests ampliados, T-20 AuthContext y 404, T-21 dividir `Admin.jsx`, T-22 constantes configurables, T-23 documentación general (parte en T-38). Pendiente de seguridad no incluida: comprobar la propiedad del recurso en `/chat/historial`, `/usuarios/{id}` y `/criticas`.

## Decisiones tomadas
- **Migraciones:** scripts SQL manuales, sin Flyway.
- **Base no relacional:** descartada.
- **`POST /reservas` directo:** eliminado.
