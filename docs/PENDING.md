# Pending work

## Failing tests (already failing on `main` before the panel work)

`./mvnw test` → 146 tests, 2 failures, 3 errors (with Docker running; without Docker the Postgres
tests are skipped and there are 2 errors). None of them comes from the panel endpoints.

| Test | Cause | Suggested fix |
|---|---|---|
| `PatientNameValidatorTest.shouldRejectEmptyTooLongAndSpecialChars` | The "too long" sample (`Viviana Alejandra Garcia Ramirez Extra`) has 38 characters, but the limit (`MAX_CHAT_LENGTH`) is now 40, so no exception is thrown. | Use a sample longer than 40 characters, or decide the real limit and align validator and test. |
| `AppointmentSheetSyncServiceTest.keepsFailedSheetWriteForRetry` | The test re-stubs `syncRepository.save(any())` with `when(...)`. That call runs the answer stubbed in `setUp` with a `null` argument → `NullPointerException`. | Re-stub with `doAnswer(...).when(syncRepository).save(any())`. |
| `JpaAppointmentRepositoryTest` | `@SpringBootTest` cannot find the configuration: `MediAgendaApplication` lives in `bootstrap`, not in a parent package of the test. | Use `@SpringBootTest(classes = MediAgendaApplication.class)`, as the panel tests do. |
| `PostgresAppointmentRepositoryTest` | Same cause as above. Only visible with Docker running (otherwise it is skipped). | Same fix. |
| `WhatsappWebhookControllerTest.shouldReplyUsingFromUserIdWhenPhoneIsMissing` | Expects a plain text reply (`sendTextMessage`) to `CO.1142953118206038` after "Hola"; nothing is sent that way. Probably the greeting flow changed (buttons/list, or the username handling from `cb30b4c`). | Check which client method the greeting uses now and update the test or the flow. Needs investigation. |

## Before deploying the panel backend

- Migrations `V5` to `V7` were verified on local Postgres 16 (2026-12-02). Check the Railway Postgres version.
- Set `PANEL_JWT_SECRET`, `PANEL_ADMIN_USERNAME` and `PANEL_ADMIN_PASSWORD` in Railway.
- Adapt `ocnilentes-web` to the English contract in `docs/PANEL-API-CONTRACT.md`.
- Order notices: create and get approval for the `orden_lista` and `orden_recordatorio` templates in Meta
  (see `docs/ORDER-NOTIFICATIONS.md`), then set `ORDER_NOTIFICATION_ENABLED=true`. Migration `V8` adds
  `lab_order_notifications`.

## Later

- Appointment audit: record which panel user created, edited or cancelled an appointment
  (`appointment_events` only stores the patient phone). Lab orders already store `created_by` and `delivered_by`.
- Order search without a date range when searching by name or number (currently `from` is required).
- Rate limit counters are in memory: fine for one instance, not shared across several.
- Show in the panel whether an order was notified (and a manual resend), using `lab_order_notifications`.
