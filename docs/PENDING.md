# Pending work

## Failing tests (already failing on `main` before the panel work)

`./mvnw test` → 144 tests, 2 failures, 2 errors. None of them comes from the panel endpoints.

| Test | Cause | Suggested fix |
|---|---|---|
| `PatientNameValidatorTest.shouldRejectEmptyTooLongAndSpecialChars` | The "too long" sample (`Viviana Alejandra Garcia Ramirez Extra`) has 38 characters, but the limit (`MAX_CHAT_LENGTH`) is now 40, so no exception is thrown. | Use a sample longer than 40 characters, or decide the real limit and align validator and test. |
| `AppointmentSheetSyncServiceTest.keepsFailedSheetWriteForRetry` | The test re-stubs `syncRepository.save(any())` with `when(...)`. That call runs the answer stubbed in `setUp` with a `null` argument → `NullPointerException`. | Re-stub with `doAnswer(...).when(syncRepository).save(any())`. |
| `JpaAppointmentRepositoryTest` | `@SpringBootTest` cannot find the configuration: `MediAgendaApplication` lives in `bootstrap`, not in a parent package of the test. | Use `@SpringBootTest(classes = MediAgendaApplication.class)`, as the panel tests do. |
| `WhatsappWebhookControllerTest.shouldReplyUsingFromUserIdWhenPhoneIsMissing` | Expects a plain text reply (`sendTextMessage`) to `CO.1142953118206038` after "Hola"; nothing is sent that way. Probably the greeting flow changed (buttons/list, or the username handling from `cb30b4c`). | Check which client method the greeting uses now and update the test or the flow. Needs investigation. |

## Before deploying the panel backend

- Run the app once against Postgres (local Docker or a Railway dev environment) so Flyway applies
  `V5__panel_users`, `V6__appointments_panel` and `V7__lab_orders`. They were only tested on H2.
- Set `PANEL_JWT_SECRET`, `PANEL_ADMIN_USERNAME` and `PANEL_ADMIN_PASSWORD` in Railway.
- Adapt `ocnilentes-web` to the English contract in `docs/PANEL-API-CONTRACT.md`.

## Later

- Appointment audit: record which panel user created, edited or cancelled an appointment
  (`appointment_events` only stores the patient phone). Lab orders already store `created_by` and `delivered_by`.
- Order search without a date range when searching by name or number (currently `from` is required).
- Rate limit counters are in memory: fine for one instance, not shared across several.
- WhatsApp "your order is ready" notice: listen to `LabOrdersArrivedEvent` with `@TransactionalEventListener`.
