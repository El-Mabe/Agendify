# Web panel API contract (Agendify)

Source of truth for `ocnilentes-web`. It replaces the Spanish names in `ENDPOINTS-BACKEND-AGENDIFY.md`.

## General rules

- Base path: `/api/v1`. Auth: `Authorization: Bearer <token>`. Public: `POST /auth/login`, `/public/**`.
- CORS: browsers may call `/api/v1/**` from the origins in `PANEL_CORS_ALLOWED_ORIGINS` (comma-separated,
  default `https://ocnilentes.github.io`; the `local` profile adds `http://localhost:4200`). No cookies.
- Roles: `SUPER_ADMIN`, `ADMIN`, `DOCTOR`, `RECEPTIONIST`, `ORDER_MANAGER`. `SUPER_ADMIN` can do everything an
  `ADMIN` can, and is the only role that manages admins.
- Deactivating a user or changing their role invalidates their current token at once (`401 SESSION_INVALID`);
  the user signs in again to get a token with the new role.
- Dates `YYYY-MM-DD`, times `HH:mm`, time zone `America/Bogota`.
- Errors: `{ "code", "message", "timestamp", "path", "details"? }`. `message` is English; translate in the
  front using `code`. `details` appears only when the front needs extra data (e.g. which order failed).
- Status codes: `401` invalid/expired session (`SESSION_INVALID`), `403` wrong role (`FORBIDDEN`),
  `404` unknown id, `409` conflict, `422` validation. Empty lists are `200 []`, never `404`.

## Auth

### `POST /auth/login`

```json
// request
{ "username": "reception", "password": "••••" }
// 200
{ "token": "eyJ...", "user": { "id": "u-1", "name": "Reception", "role": "RECEPTIONIST" } }
```

`user.office` (`"A" | "B"`) is present only when `role = DOCTOR`.
Errors: `422 MISSING_CREDENTIALS`, `401 INVALID_CREDENTIALS`, `429 RATE_LIMITED` (more than 10 attempts per
minute from the same IP; wait the seconds in `Retry-After`). Token lifetime: 12 h, no refresh.

### `GET /auth/me`

Returns the same `user` object. `401 SESSION_INVALID` when the token is missing, expired or the user was deactivated.

## Users

Roles: SUPER_ADMIN, ADMIN. `SUPER_ADMIN` manages every user. `ADMIN` manages only `DOCTOR`, `RECEPTIONIST`
and `ORDER_MANAGER`: other admins and super admins are invisible to it (`404 USER_NOT_FOUND`), and assigning
them returns `403 FORBIDDEN`. Nobody can change their own role or deactivate themselves
(`422 CANNOT_CHANGE_OWN_ACCESS`); there is always at least one active super admin (`422 LAST_SUPER_ADMIN`).

User object:

```json
{ "id": "u-1", "username": "ana.reception", "name": "Ana", "role": "DOCTOR", "office": "A", "active": true }
```

`office` is present only when `role = DOCTOR`.

### `GET /panel/users`

List of user objects, sorted by username. An `ADMIN` sees itself and the staff it manages.

### `POST /panel/users`

```json
{ "username": "ana.reception", "password": "••••••••", "name": "Ana", "role": "RECEPTIONIST", "office": null }
```

`201` with the user object.

| Status | Code | When |
|---|---|---|
| 409 | `USERNAME_TAKEN` | Username already exists (case-insensitive) |
| 422 | `INVALID_USERNAME` | Not 3-60 characters of `a-z`, `0-9`, `.`, `_`, `-` (stored lowercase) |
| 422 | `INVALID_PASSWORD` | Not 8-72 characters |
| 422 | `INVALID_NAME` | Empty or over 120 characters |
| 422 | `OFFICE_REQUIRED` | `role = DOCTOR` without `office` |
| 403 | `FORBIDDEN` | The role cannot be assigned by the caller |

### `PATCH /panel/users/{id}`

```json
{ "name": "Ana Ruiz", "role": "DOCTOR", "office": "B", "active": false }
```

Every field is optional; omitted fields stay as they are. The username never changes. `200` with the user
object.

### `POST /panel/users/{id}/password`

```json
{ "password": "••••••••" }
```

A manager sets a new password for a user it manages. `204`.

### `POST /auth/password`

Any signed-in user changes their own password. `204`; `422 INVALID_CURRENT_PASSWORD` when the current one is
wrong.

```json
{ "currentPassword": "••••••••", "newPassword": "••••••••" }
```

## Appointments

Appointment shape:

```json
{
  "id": "5f0c...",
  "date": "2026-12-02",
  "time": "08:20",
  "office": "A",
  "patientName": "Ana Perez",
  "documentNumber": "1000000001",
  "phone": "573001112233",
  "notes": "Control",
  "attendance": "LLEGO",
  "origin": "MANUAL",
  "additional": false
}
```

- `attendance`: `CONFIRMO | LLEGO | ASISTIO | NO_ASISTIO | CANCELO | null` (shared with Google Sheets, not translated).
- `origin`: `BOT | SHEET | MANUAL`.
- `additional`: `true` for an appointment booked on purpose outside the office hours of that day.
- `phone` is returned normalized (`57` + 10 digits for Colombian mobiles).

### `GET /panel/appointments?from=YYYY-MM-DD&to=YYYY-MM-DD&office=A`

Roles: ADMIN, RECEPTIONIST, DOCTOR. `from` is required; `to` defaults to `from`; max range 31 days.
`office` is optional (both offices when omitted). For `DOCTOR` the server forces the doctor's own office.
Only active appointments, ordered by date and time.
Errors: `422 INVALID_RANGE`, `422 RANGE_TOO_LARGE`.

### `POST /panel/appointments`

Roles: ADMIN, RECEPTIONIST. Today and future dates are allowed (only the WhatsApp bot forbids today).

```json
{ "date": "2026-12-02", "time": "08:40", "office": "A", "patientName": "Ana Perez",
  "documentNumber": "1000000001", "phone": "3001112233", "notes": "", "attendance": null }
```

Optional `additional: true` books outside the office hours of that day (before, after or at lunch), from 06:00 to
20:40. Sundays, holidays and schedule blocks still apply. The bot never offers those times, only that slot is
used, and it does not prevent changing or removing special hours. It is not copied to Google Sheets, and `PATCH`
never changes it.

`201` with the created appointment (`origin = MANUAL`). Errors:

| Status | Code | When |
|---|---|---|
| 409 | `SLOT_TAKEN` | Date, time and office already booked |
| 422 | `SLOT_UNAVAILABLE` | Lunch, Sunday, holiday, schedule block or outside office hours |
| 422 | `NOT_ADDITIONAL` | `additional` inside the office hours: book it as a regular appointment |
| 422 | `INVALID_ADDITIONAL_TIME` | `additional` outside 06:00-20:40 or not on a 20-minute slot |
| 422 | `PAST_DATE` | Date before today |
| 422 | `DUPLICATE_PATIENT_DAY` | Same document number already has an appointment that day |
| 422 | `INVALID_PATIENT_NAME` | Empty, not letters/spaces, or longer than 40 characters |
| 422 | `INVALID_DOCUMENT_NUMBER` | Not 6 to 10 digits |
| 422 | `INVALID_PHONE` | Not a valid phone number |
| 422 | `INVALID_TIME` | Time not in `HH:mm` |
| 422 | `INVALID_ATTENDANCE` | Unknown attendance value |
| 422 | `NOTES_TOO_LONG` | Notes longer than 500 characters |
| 422 | `VALIDATION_ERROR` | Missing date/time/office or malformed body |

### `PATCH /panel/appointments/{id}`

Roles: ADMIN, RECEPTIONIST. Always send the five fields; date, time and office never change.

```json
{ "patientName": "...", "documentNumber": "...", "phone": "...", "notes": "...", "attendance": "ASISTIO" }
```

`200` with the updated appointment. Same validation codes as create, plus `404 APPOINTMENT_NOT_FOUND`.

### `DELETE /panel/appointments/{id}`

Roles: ADMIN, RECEPTIONIST. `204`. The appointment is marked cancelled (history and reminders stay consistent)
and disappears from the list. `404 APPOINTMENT_NOT_FOUND` for an unknown id.

Side effects: create, update and delete are mirrored to Google Sheets like bot appointments, and WhatsApp
reminders apply to panel appointments too. `notes` lives only in the database (no Sheets column).
Create and update also store the patient when the document number is new; an existing patient is never changed.
Booking with a wrong document number therefore leaves that patient stored; correcting the appointment stores the
right one but does not delete the wrong one.

## Patients

### `POST /panel/patients/lookup`

Roles: ADMIN, RECEPTIONIST. Read-only; prefills the appointment form.

```json
// request
{ "documentNumber": "1000000001" }
// 200
{ "found": true, "patientName": "Ana Perez", "phone": "573001112233" }
// 200, unknown patient
{ "found": false, "patientName": null, "phone": null }
```

`phone` is also `null` when the stored value is not a real phone number (e.g. an internal WhatsApp id).
Errors: `422 INVALID_DOCUMENT_NUMBER` (missing or not 6 to 10 digits), `429 RATE_LIMITED` with `Retry-After`
(more than 60 lookups per minute by the same user; every lookup counts, also invalid or not found).

## Schedule blocks

Days or time ranges that cannot be booked (the WhatsApp bot does not offer them and
`POST /panel/appointments` answers `422 SLOT_UNAVAILABLE`). Roles: read = SUPER_ADMIN, ADMIN, RECEPTIONIST,
DOCTOR (a doctor only gets her office's blocks and the ones for both offices); create and delete =
SUPER_ADMIN, ADMIN, RECEPTIONIST.

Block shape:

```json
{ "id": "9c1e...", "date": "2026-12-24", "startTime": null, "endTime": null, "office": null,
  "fullDay": true, "reason": "Cierre por fiestas", "createdAt": "2026-12-06T15:20:00Z", "createdBy": "Ana" }
```

- `office`: `"A" | "B" | null` (`null` = both offices).
- `startTime`/`endTime` (`HH:mm`, on the hour, `:20` or `:40`): both `null` for a full day; `endTime` is exclusive
  (`10:00`-`12:00` blocks up to the 11:40 slot).
- `createdBy`: display name of the panel user who created it; `null` for blocks made before the panel.

### `GET /panel/schedule-blocks?from=YYYY-MM-DD&to=YYYY-MM-DD`

Both optional: `from` defaults to today, `to` to `from` + 60 days. Max 366 days. Ordered by date and time.
Errors: `422 INVALID_RANGE`, `422 BLOCK_RANGE_TOO_LARGE` (`details.maxDays`).

### `POST /panel/schedule-blocks`

```json
{ "date": "2027-01-04", "endDate": "2027-01-15", "startTime": null, "endTime": null, "office": "A",
  "reason": "Vacaciones" }
```

`endDate` is optional (inclusive): one block per day, Sundays skipped, max 92 days. `201` with the list of
created blocks.

| Status | Code | When |
|---|---|---|
| 409 | `SCHEDULE_BLOCK_CONFLICT` | Appointments inside the block; nothing saved. `details.conflicts`: `[{ id, date, time, office, patientName }]` |
| 422 | `PAST_DATE` | `date` before today |
| 422 | `INVALID_RANGE` | `endDate` before `date` |
| 422 | `BLOCK_RANGE_TOO_LARGE` | More than 92 days (`details.maxDays`) |
| 422 | `INVALID_BLOCK_TIME` | Only one of the times, start not before end, not `HH:mm`, or not on a 20-minute slot |
| 422 | `NOTHING_TO_BLOCK` | Only Sundays, or the time range has no office hours |
| 422 | `REASON_TOO_LONG` | `reason` over 200 characters |
| 422 | `VALIDATION_ERROR` | Missing `date`, bad `office` or malformed body |

### `DELETE /panel/schedule-blocks/{id}`

`204`. `404 SCHEDULE_BLOCK_NOT_FOUND` for an unknown id.

## Schedule exceptions

Special hours of one office on one date: they replace the regular hours that day (bot, panel and blocks).
Sundays and holidays stay closed, and schedule blocks apply on top. Same roles as schedule blocks; a doctor
only gets her office.

```json
{ "id": "4f2a...", "date": "2026-12-29", "office": "A", "startTime": "07:00", "endTime": "15:00",
  "lunchStart": "12:00", "lunchEnd": "13:00", "reason": "Cirugia", "updatedAt": "2026-12-22T15:20:00Z",
  "updatedBy": "Ana" }
```

- Times are `HH:mm`, on the hour, `:20` or `:40`. `endTime` is exclusive (`15:00` = last slot at 14:40).
- `lunchStart`/`lunchEnd`: both `null` for no lunch.

### `GET /panel/schedule-exceptions?from=YYYY-MM-DD&to=YYYY-MM-DD`

Same defaults and limits as blocks. Errors: `422 INVALID_RANGE`, `422 EXCEPTION_RANGE_TOO_LARGE`.

### `POST /panel/schedule-exceptions`

Body: `date`, `endDate` (optional, inclusive), `office`, `startTime`, `endTime`, `lunchStart`, `lunchEnd`,
`reason`. `office` `null` or absent = both offices with the same hours: one item per office, and a conflict in
either one saves nothing. Creates **or replaces** (same id) the exception of each day; Sundays and holidays are
skipped, max 92 days. `200` with the saved list.

| Status | Code | When |
|---|---|---|
| 409 | `SCHEDULE_EXCEPTION_CONFLICT` | Appointments outside the new hours; nothing saved. `details.conflicts` as in blocks |
| 422 | `PAST_DATE` / `INVALID_RANGE` / `EXCEPTION_RANGE_TOO_LARGE` | Bad dates |
| 422 | `INVALID_SCHEDULE_TIME` | Start or end missing, inverted, or not on a 20-minute slot |
| 422 | `INVALID_LUNCH_TIME` | Only one lunch time, not inside the working hours, or not on a 20-minute slot |
| 422 | `CLINIC_CLOSED` | Only Sundays or holidays |
| 422 | `REASON_TOO_LONG` | `reason` over 200 characters |
| 422 | `VALIDATION_ERROR` | Missing `date`, bad `office` or malformed body |

### `DELETE /panel/schedule-exceptions/{id}`

`204`: back to the regular hours. `409 SCHEDULE_EXCEPTION_CONFLICT` when an appointment would be left outside
them; `404 SCHEDULE_EXCEPTION_NOT_FOUND` for an unknown id.

## Lab orders

Roles: ADMIN, ORDER_MANAGER.

Order shape:

```json
{
  "id": "1b2c...",
  "orderNumber": "OC-7",
  "laboratory": "Lab X",
  "saleDate": "2026-11-28",
  "arrivalDate": "2026-12-02",
  "patientName": "Ana Pérez",
  "phone": "573001112233",
  "lensType": "Monofocal",
  "cost": 1000,
  "price": 3000,
  "profit": 2000,
  "storageSlot": "4",
  "status": "READY",
  "deliveredAt": "2026-12-03T15:20:00Z"
}
```

- `status`: `READY | DELIVERED`. `deliveredAt` is present only once delivered.
- `cost` is optional: an order can be registered with only its `price`. Then `cost` and `profit` are absent
  (unknown, not zero). They will feed a later profit report.
- `profit = price - cost`, computed by the server. `arrivalDate` is the registration day (Bogotá), set by the server.
- `orderNumber` is stored in uppercase and is unique (`oc-7` and `OC-7` are the same order).
- Amounts are whole Colombian pesos. `storageSlot` is optional (max 20 characters) while the order is
  `READY`. It is the storage slot of the seller who sold it (see [Sellers](#sellers)).

### `GET /panel/orders?from=YYYY-MM-DD&to=YYYY-MM-DD&dateType=ARRIVAL&q=&status=&sort=`

Two modes:

**By date range** (`from` present). Same as always:

- `from` and `to` (optional, defaults to `from`): inclusive range, max 31 days.
- `dateType` (optional): which date the range applies to. `ARRIVAL` (default) = day the order arrived
  from the lab; `SALE` = day it was sold and sent to the lab.
- `q` (optional): matches order number, patient name or phone, ignoring case and accents.
  A phone written with spaces or dashes is matched by its digits.
- `status` (optional): `READY` or `DELIVERED`.
- Newest first by the chosen date. No results → `200 []`.
- Errors: `422 VALIDATION_ERROR` (bad value), `422 INVALID_RANGE`, `422 RANGE_TOO_LARGE`.

**Across all dates** (no `from`). For the global search and the list of orders waiting to be picked up:

- Needs `q` or `status` (or both). Neither → `422 VALIDATION_ERROR`.
- `q`, once normalized (lowercase, no accents, a phone reduced to its digits), must have at least 3
  characters → otherwise `422 QUERY_TOO_SHORT`.
- `to` or `dateType` without `from` → `422 VALIDATION_ERROR`.
- Sorted by arrival date: `sort=ARRIVAL_DESC` (default, newest first) or `sort=ARRIVAL_ASC` (oldest first,
  for the pending list). Ties: most recently created first. Unknown `sort` → `422 VALIDATION_ERROR`.
  `sort` is ignored in the date range mode.
- At most **50** orders. Exactly 50 means there may be more: the panel asks the user to narrow the search.
- Same order shape and `q`/`status` rules as the date range mode.

### `GET /panel/orders/summary`

Counters for the header of the orders screen. Roles: same as the other order endpoints.

```json
// 200
{ "pending": 63, "overdue": 5, "overdueDays": 7, "oldestPendingArrival": "2026-12-01" }
```

- `pending`: orders with status `READY`, any date.
- `overdue`: `READY` orders that arrived `overdueDays` or more days ago (Bogotá), i.e.
  `arrivalDate <= today - overdueDays`. `overdueDays` is the last pickup reminder day
  (`ORDER_REMINDER_DAYS`, default `3,7` → 7); 7 if no reminders are configured.
- `oldestPendingArrival`: earliest `arrivalDate` among `READY` orders; `null` when `pending` is 0.

### `POST /panel/orders/arrivals`

The "Finish" button of the daily sheet. All or nothing: if one order fails, none is saved.

```json
// request
{ "orders": [
  { "orderNumber": "OC-8", "laboratory": "Lab X", "saleDate": "2026-11-28", "patientName": "...",
    "phone": "...", "lensType": "...", "cost": 1000, "price": 3000, "storageSlot": "5" },
  { "orderNumber": "OC-9", "laboratory": "Lab X", "saleDate": "2026-11-28", "patientName": "...",
    "phone": "...", "lensType": "...", "price": 3000, "storageSlot": "7", "status": "DELIVERED" }
] }
// 200
{ "received": 2, "delivered": 1, "noticeStatus": "SENDING", "noticesAt": null }
```

- `status` (optional, per order): `READY` (default) or `DELIVERED`.
- `DELIVERED` = the patient picked it up before it was registered. It is saved already delivered, in the
  same transaction, exactly as `PATCH` → `DELIVERED` would do: `deliveredAt` = now, `deliveredBy` = the user,
  and the seller who earns the commission = the active seller whose `storageSlot` matches (ignoring case).
  **No WhatsApp notice or reminder is ever sent for it.**
- `received`: orders saved. `delivered`: how many of them were saved as `DELIVERED`.
- `noticeStatus` / `noticesAt` refer to the `READY` orders of the batch: `SENDING` (now), `SCHEDULED`
  (at `noticesAt`, Bogotá time), `DISABLED` (notices off), or `NONE` when the batch has no `READY` order.

Errors carry `details.index` (0-based position in `orders`) and, when known, `details.orderNumber`:

| Status | Code | When |
|---|---|---|
| 409 | `DUPLICATE_ORDER_NUMBER` | Number repeated in the batch or already registered |
| 422 | `EMPTY_BATCH` / `BATCH_TOO_LARGE` | No orders, or more than 200 |
| 422 | `INVALID_ORDER_NUMBER` | Missing or longer than 40 characters |
| 422 | `INVALID_LABORATORY` / `INVALID_LENS_TYPE` | Missing or longer than 120 characters |
| 422 | `INVALID_PATIENT_NAME` | Missing or longer than 200 characters |
| 422 | `INVALID_SALE_DATE` | Missing or in the future |
| 422 | `INVALID_PHONE` | Not a valid phone number |
| 422 | `INVALID_AMOUNT` | Price missing, or price/cost (when sent) not a whole number ≥ 0 (`details.field` says which) |
| 422 | `INVALID_STORAGE_SLOT` | Longer than 20 characters |
| 422 | `INVALID_STATUS` | `status` is not `READY` or `DELIVERED` |
| 422 | `SLOT_REQUIRED` | `DELIVERED` without `storageSlot` |
| 422 | `UNKNOWN_SLOT` | `DELIVERED` and no active seller has that slot (`details.storageSlot`) |

### `POST /panel/orders`

Registers a single arrived order. Same body as one item of `orders` in `/arrivals` and the same rules and
error codes (`details.index` is always `0`). `201` with the created order.

### `PATCH /panel/orders/{id}`

```json
{ "status": "DELIVERED" }   // or { "storageSlot": "7" }; both together are allowed
```

- Only `status` and `storageSlot` are accepted; any other field → `422 FIELD_NOT_EDITABLE` (`details.field`).
- `READY → DELIVERED` records who delivered it and when, and fixes the seller who earns the commission: the
  active seller whose `storageSlot` matches the order's (ignoring case). Sending the current status again is a no-op.
  - No slot → `422 SLOT_REQUIRED`. No active seller with that slot → `422 UNKNOWN_SLOT` (`details.storageSlot`).
  - A slot sent in the same request is applied first, so `{ "status": "DELIVERED", "storageSlot": "7" }` works.
- Once delivered, `storageSlot` cannot change → `422 ORDER_LOCKED` (sending the same value is allowed).
- `DELIVERED → READY` → `422 INVALID_STATUS_TRANSITION`.
- Unknown status → `422 INVALID_STATUS`. Unknown id → `404 ORDER_NOT_FOUND`.
- `200` with the updated order.

## Sellers

Roles: SUPER_ADMIN, ADMIN. `ORDER_MANAGER` may only `GET` the list (to pick a slot when registering orders).

Each seller owns one storage slot ("casilla"); a delivered order with that slot earns them commission.

```json
{ "id": "s-1", "name": "Carlos", "storageSlot": "4", "active": true }
```

### `GET /panel/sellers`

All sellers, active and inactive, by name.

### `POST /panel/sellers`

`{ "name": "Carlos", "storageSlot": "4", "active": true }` (`active` optional, default `true`). `201` with the seller.

### `PATCH /panel/sellers/{id}`

Any of `name`, `storageSlot`, `active`; fields not sent keep their value. `200` with the seller. Deactivate
instead of deleting: orders already delivered keep their seller.

| Status | Code | When |
|---|---|---|
| 404 | `SELLER_NOT_FOUND` | Unknown id |
| 409 | `SELLER_SLOT_TAKEN` | Another active seller already has that slot (ignoring case) |
| 422 | `INVALID_SELLER_NAME` | Missing or longer than 120 characters |
| 422 | `INVALID_STORAGE_SLOT` | Missing or longer than 20 characters |

## Reports

Roles: SUPER_ADMIN, ADMIN. Each report is a sub-path of `/panel/reports`.

### `GET /panel/reports/commissions?weekOf=YYYY-MM-DD&rate=3`

Weekly sales commission: `rate` percent of the sale `price` of every order **delivered** in the pay week.

- The pay week runs **Saturday 00:00 to Friday 23:59** (Bogotá), by `deliveredAt`. Salespeople are paid on
  Saturday for the week that closed the day before.
- `weekOf` (optional): any day of the week to report; defaults to today.
- `rate` (optional): percentage, `> 0` and `≤ 100`, up to two decimals. Defaults to `COMMISSION_DEFAULT_RATE`
  (3). Invalid → `422 INVALID_RATE`.
- Each order's commission is rounded half-up to whole pesos; totals add the rounded values.
- The seller is the one fixed at delivery. Orders delivered before sellers existed are assigned by their
  current slot; with no matching active seller they go to `unassigned`.

```json
{
  "weekStart": "2026-11-28",
  "weekEnd": "2026-12-04",
  "rate": 3,
  "totals": { "orders": 3, "sales": 430000, "commission": 12900 },
  "sellers": [
    { "sellerId": "s-1", "name": "Carlos", "storageSlot": "4", "orders": 2, "sales": 350000, "commission": 10500,
      "items": [
        { "orderId": "1b2c...", "orderNumber": "OC-7", "patientName": "Ana Pérez", "lensType": "Monofocal",
          "storageSlot": "4", "price": 100000, "deliveredAt": "2026-12-01T15:00:00Z", "commission": 3000 }
      ] }
  ],
  "unassigned": null
}
```

`sellers` is ordered by name. `unassigned` has the same shape as a seller (with `sellerId`, `name` and
`storageSlot` null), or is `null` when every order has a seller.

### `GET /panel/reports/attendance?period=DAY&date=YYYY-MM-DD`

Patients who attended (`attendance = ASISTIO`), computed on every request.

- `period` (optional): `DAY` (default), `WEEK` (Monday to Saturday), `MONTH` or `YEAR`.
- `date` (optional): any day inside the period; defaults to today.
- `totals`: `officeA`, `officeB`, `additional` and `whatsapp` (booked through the bot) are parts of `attended`.
  `absent` is `NO_ASISTIO`. `cancelled` counts cancelled appointments up to today, except when the patient keeps another one
  that same day (rescheduling is cancel + create). `unresolved` counts appointments whose
  time already passed without a final attendance (empty, `CONFIRMO` or `LLEGO`); they are not in `attended`.
- `buckets`: one row per day (`WEEK`, `MONTH`) or per month (`YEAR`), including the empty ones; `[]` for `DAY`.
- `previous`: `{ from, to, attended }` of the period before, or `null` for `DAY` and periods not started. While the
  requested period is running, it only covers the same stretch (up to the same day and time).
- `hours`: `[{ "hour": 8, "attended": 12 }]`, attended patients by hour of the appointment; `[]` for `DAY`.
- `patients` and `unresolved` (lists): only for `DAY`; `[]` otherwise.
- Unknown `period` or malformed `date` → `422 VALIDATION_ERROR`.

```json
{
  "period": "DAY", "from": "2026-12-22", "to": "2026-12-22",
  "totals": { "attended": 1, "officeA": 1, "officeB": 0, "additional": 0,
              "whatsapp": 1, "absent": 0, "cancelled": 0, "unresolved": 1 },
  "previous": null,
  "buckets": [],
  "hours": [],
  "patients": [
    { "id": "5f0c...", "time": "08:20", "office": "A", "patientName": "Ana Perez",
      "documentNumber": "1000000001", "additional": false }
  ],
  "unresolved": [
    { "id": "7a1b...", "time": "09:00", "office": "A", "patientName": "Luis Gomez",
      "documentNumber": "1000000002", "additional": false }
  ]
}
```

A bucket is `{ "from": "2026-12-22", "totals": { ... } }`.

## Public order lookup

### `GET /public/orders/{orderNumber}`

No login. Case-insensitive (`oc-7` finds `OC-7`).

```json
// 200, order found
{ "status": "READY" }          // or "DELIVERED"

// 200, order not found (same answer, so it does not reveal which numbers exist)
{ "status": null, "message": "Still at the lab or does not exist." }
```

- Never returns name, phone, document number, prices or storage slot.
- Rate limit per client IP: 20 requests per minute by default. Over the limit →
  `429 RATE_LIMITED` with a `Retry-After` header (seconds).
