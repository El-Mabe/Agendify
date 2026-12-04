# Lab order WhatsApp notices

## Flow

| Stage | When | Template |
|---|---|---|
| 0 · Order ready | Right after the batch of arrivals is saved (`POST /panel/orders/arrivals` or `POST /panel/orders`) | `orden_lista` |
| 1 · First reminder | 3 days after arrival, if still `READY` | `orden_recordatorio` |
| 2 · Second reminder | 7 days after arrival, if still `READY` | `orden_recordatorio` |

Rules:

- Only Monday to Saturday, 08:00 to 14:00 (Bogotá). A batch saved outside that window is notified at
  08:00 on the next send day. Reminders that fall on a Sunday go out on Monday.
- Delivering the order (`DELIVERED`) stops every pending notice.
- At most one message per order per day, and stages go in order.
- If Meta fails, the notice is retried every 15 minutes, up to 3 attempts. A phone that is not a
  WhatsApp number is recorded as `SKIPPED` and never retried.
- Every notice is stored in `lab_order_notifications` (status, attempts, Meta message id, error).
- Holidays are not skipped (the notice only says the order is ready).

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
| `ORDER_NOTIFICATION_START_HOUR` / `END_HOUR` | `8` / `14` | Send window (end hour exclusive) |

## Creating the templates in Meta

WhatsApp Manager → Message templates → Create template:

- Category: **Utility** (order status updates; not Marketing, which costs more and can be blocked).
- Language: **Spanish (COL)**, the same as `ORDER_TEMPLATE_LANGUAGE`.
- Variable type: **Number** (`{{1}}`, `{{2}}`). Meta asks for sample values: `Ana` and `OC-1024`.
- Meta rules: a variable cannot be the first or last thing in the body, no promotional text
  (discounts, offers) or the template is moved to Marketing.
- Approval usually takes minutes to a day.

### `orden_lista`, recommended option

> Hola {{1}}, tus lentes de la orden {{2}} ya llegaron y están listos para recoger en Ocnilentes.
>
> Te esperamos de lunes a sábado hasta las 6:00 p. m. Al llegar, indica tu número de orden.

Footer: `Mensaje automático. No es necesario responder.`

Shorter alternative:

> Hola {{1}}, ¡buenas noticias! Tu orden {{2}} ya está lista. Puedes pasar por ella a Ocnilentes de lunes a sábado hasta las 6:00 p. m.

### `orden_recordatorio`, recommended option

> Hola {{1}}, te recordamos que tus lentes de la orden {{2}} siguen esperándote en Ocnilentes.
>
> Puedes recogerlos de lunes a sábado hasta las 6:00 p. m.

Footer: `Mensaje automático. No es necesario responder.`

Alternative with a softer tone:

> Hola {{1}}, tu orden {{2}} sigue disponible para recoger en Ocnilentes. Si ya pasaste por ella, ignora este mensaje.

The same reminder template is used on day 3 and on day 7.

## If the patient replies

Recommended: keep the footer "No es necesario responder" and do nothing special in the bot. If the patient
writes anyway, the bot answers as with any message (greeting and menu), which also lets them book an
appointment. Quick reply buttons are not used: they would need extra handling in the webhook.
