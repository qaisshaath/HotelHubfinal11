# HotelHub - Final Project Build

Java 17 console application for the HotelHub Advanced Software Engineering assignment.

## Scope

This project implements Parts A, B and C from the supplied assignment and includes a full design document, PlantUML sources and automated acceptance runner. **Part D is intentionally excluded because the team reports that the instructor cancelled the Change Request.** The original assignment PDF contains Part D, so retain the instructor's cancellation notice if the course requires evidence.

## Requirements

- JDK 17 or later.
- No external runtime libraries are required.
- The supplied third-party SDK source files are under `src/main/java/com/thirdparty/` and are preserved unmodified.
- Run commands from this project directory so `rooms.txt` is found.

## Build

```bash
./build.sh
```

The build uses `javac --release 17` and writes classes to `target/classes`.

## Run the console app

```bash
./run.sh
```

Or select a room file explicitly:

```bash
./run.sh rooms.txt
```

Console roles:

1. Receptionist - bookings, payments, check-in/out, cancellation, no-show, listing, undo and redo.
2. Housekeeping - pending/completed cleaning tasks and room cleaning.
3. Manager - pricing policy, payment provider, monthly report export and audit log.
4. Run acceptance scenarios.

## Run automated acceptance checks

```bash
./test.sh
```

The runner executes the 24 Appendix A scenarios (P1-P5, Y1-Y3, R1-R5, L1-L8, U1-U3) plus ten additional rule checks. The current recorded result is **34 PASS, 0 FAIL**. Detailed output is in `acceptance-test-output.txt`.

## Project layout

```text
src/main/java/com/hotelhub/
  domain/Domain.java                 Value objects, entities, state classes, exceptions
  factory/RoomLoading.java          Factory Method and rooms.txt loader
  pricing/Pricing.java              Strategy and Decorator
  payment/Payments.java             Payment adapters and gateway registry
  notification/Notifications.java   Observer event bus and listeners
  repository/Repositories.java      Repository interfaces and in-memory stores
  service/HotelService.java         Application use cases
  command/Commands.java             Commands and undo/redo history
  report/MonthlyReport.java         Monthly occupancy/revenue report
  ui/ConsoleApp.java                Receptionist/Housekeeping/Manager menus
  Main.java                         Composition root
  AcceptanceRunner.java             Appendix A automated scenarios

docs/
  Design-Document.md
  HotelHub-Design-Document.pdf
  Acceptance-Test-Results.md
  Verification-Report.md
  Console-Smoke-Test.txt
  Team-Submission-Checklist.md
  HotelHub-overview.puml
  HotelHub-domain.puml
  HotelHub-patterns.puml
  HotelHub-repositories-ui.puml
  *.png, *.svg                       Rendered class/architecture diagrams
```

## Submission reminders

- Complete the contribution statement with the real team members and work distribution.
- Review/understand all code and be ready for the individual project discussion.
- Use actual feature branches and pull requests with teammate reviews if the team submission still requires that workflow. This local artifact does not fabricate PRs or reviews.
- A local Git tag `v1.0` is included. Since Part D is reported cancelled, no `v1.1` tag is created.
- Keep the instructor's actual communication cancelling Part D with the submission, because that cancellation is not present in the supplied PDF.
