# Web panel API contract (Agendify)

Source of truth for `ocnilentes-web`. It replaces the Spanish names in `ENDPOINTS-BACKEND-AGENDIFY.md`.

## General rules

- Base path: `/api/v1`. Auth: `Authorization: Bearer <token>`. Public: `POST /auth/login`, `/public/**`.
- Roles: `ADMIN`, `DOCTOR`, `RECEPTIONIST`, `ORDER_MANAGER`.
- Dates `YYYY-MM-DD`, times `HH:mm`, time zone `America/Bogota`.
- Errors: `{ "code", "message", "timestamp", "path" }`. `message` is English; translate in the front using `code`.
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
Errors: `422 MISSING_CREDENTIALS`, `401 INVALID_CREDENTIALS`. Token lifetime: 12 h, no refresh.

### `GET /auth/me`

Returns the same `user` object. `401 SESSION_INVALID` when the token is missing, expired or the user was deactivated.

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
  "origin": "MANUAL"
}
```

- `attendance`: `CONFIRMO | LLEGO | ASISTIO | NO_ASISTIO | CANCELO | null` (shared with Google Sheets, not translated).
- `origin`: `BOT | SHEET | MANUAL`.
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

`201` with the created appointment (`origin = MANUAL`). Errors:

| Status | Code | When |
|---|---|---|
| 409 | `SLOT_TAKEN` | Date, time and office already booked |
| 422 | `SLOT_UNAVAILABLE` | Lunch, Sunday, holiday or outside office hours |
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
