# Lab order WhatsApp notices

## Flow

| Stage | When | Template |
|---|---|---|
| 0 · Order ready | Right after the batch of arrivals is saved (`POST /panel/orders/arrivals` or `POST /panel/orders`) | `orden_lista` |
| 1 · First reminder | 3 days after arrival, if still `READY` | `orden_recordatorio` |
| 2 · Second reminder | 7 days after arrival, if still `READY` | `orden_recordatorio` |

Rules:

- Only Monday to Saturday, 08:00 to 17:00 (Bogotá), and never on holidays (Colombian national holidays
  plus the clinic's own closures in the Festivos tab). A batch saved outside that window is notified at
  08:00 on the next send day. Reminders that fall on a Sunday or a holiday go out on the next send day.
- Delivering the order (`DELIVERED`) stops every pending notice.
- At most one message per order per day, and stages go in order.
- If Meta fails, the notice is retried every 15 minutes, up to 3 attempts. A phone that is not a
  WhatsApp number is recorded as `SKIPPED` and never retried.
- Every notice is stored in `lab_order_notifications` (status, attempts, Meta message id, error).
- `POST /panel/orders/arrivals` answers `noticeStatus` (`SENDING`, `SCHEDULED` or `DISABLED`) and, when
  scheduled, `noticesAt` (Bogotá local time, e.g. `2026-12-07T08:00:00`), so the panel can tell the order
  manager when the patients will be notified.
- At startup the log shows the configuration in effect (`Order notices enabled=... sendDays=... window=...`),
  and a saved batch that is not notified right away logs why (disabled or outside the window).

Both templates receive two parameters, in this order: `{{1}}` = patient first name, `{{2}}` = order number.
**The templates must have exactly these two variables.**

## Configuration (Railway variables)

| Variable | Default | Meaning |
|---|---|---|
| `ORDER_NOTIFICATION_ENABLED` | `false` | Turn on once both templates are approved |
| `ORDER_READY_TEMPLATE` | `orden_lista` | Template name in Meta |
| `ORDER_REMINDER_TEMPLATE` | `orden_recordatorio` | Template name in Meta |
| `ORDER_TEMPLATE_LANGUAGE` | `es_CO` | Language chosen when creating the templates |
| `ORDER_REMINDER_DAYS` | `3,7` | Days after arrival for each reminder |
| `ORDER_NOTIFICATION_START_HOUR` / `END_HOUR` | `8` / `17` | Send window (end hour exclusive) |
| `ORDERNOTIFICATION_SENDDAYS` | Monday to Saturday | Only for testing: e.g. add `SUNDAY`. Remove afterwards |

## Creating the templates in Meta

WhatsApp Manager → Message templates → Create template:

- Category: **Utility** (order status updates; not Marketing, which costs more and can be blocked).
- Language: **Spanish (COL)**, the same as `ORDER_TEMPLATE_LANGUAGE`.
- Variable type: **Number** (`{{1}}`, `{{2}}`). Meta asks for sample values: `Ana` and `OC-1024`.
- Meta rules: a variable cannot be the first or last thing in the body, no promotional text
  (discounts, offers) or the template is moved to Marketing.
- Approval usually takes minutes to a day.

### `orden_lista`

Header (text): `¡Tus lentes ya están listos!`

Body:

```
Hola, {{1}} 😊 ¡Tenemos buenas noticias! Tu orden ya llegó y está lista para que pases por ella:

🧾 Orden: {{2}}
📍 Lugar: Centro Comercial Petecuy, Local 119, Cra. 9 #15-35, Cali
🕘 Horario: lunes a sábado, hasta las 6:00 p. m.

Al llegar, muéstranos este mensaje o dinos tu número de orden. ¡Te esperamos! 👓
```

Footer: `Mensaje automático, no es necesario responder.`

### `orden_recordatorio` (day 3 and day 7)

Header (text): `Tus lentes te están esperando`

Body:

```
Hola, {{1}} 👋 Te recordamos que tu orden sigue lista y guardada para ti en Ocnilentes:

🧾 Orden: {{2}}
📍 Lugar: Centro Comercial Petecuy, Local 119, Cra. 9 #15-35, Cali
🕘 Horario: lunes a sábado, hasta las 6:00 p. m.

Pasa por ellos cuando puedas y empieza a disfrutarlos. ¡Te esperamos! 😊
```

Footer: `Mensaje automático, no es necesario responder.`

Notes: no emojis in the header; the opening hour of the store still has to be added if wanted
(e.g. "de 9:00 a. m. a 6:00 p. m."). `{{1}}` is the capitalized first name (e.g. "María").

## If the patient replies

Recommended: keep the footer "No es necesario responder" and do nothing special in the bot. If the patient
writes anyway, the bot answers as with any message (greeting and menu), which also lets them book an
appointment. Quick reply buttons are not used: they would need extra handling in the webhook.
