# CogniForge build repo

Business Assurance and Security Readiness Platform (ISO/IEC 27001 readiness for SMEs).

## Stack
- Backend: Java 21, Spring Boot 3.5.6, Spring Security + JWT, JdbcTemplate, Flyway, PostgreSQL 16
- Frontend: React + TypeScript + Vite + react-router-dom (plain CSS)
- Infra: Docker Compose (database only), GitHub Actions CI

## Layout
- backend/src/main/java/com/cogniforge/<module>/ : auth, compliance, controls, evidence, dashboard, actions, policy
- backend/src/main/resources/db/migration/ : Flyway files, one folder, numbered by module
  (M1 V1-9, M3 V20-29, M4 V30-39, M5 V40-49, M6 V50-59, M7 V60-69; V22 is assessments)
- frontend/src/{api,auth,components,pages}
- Tests mirror main packages. Use JUnit + MockMvc + AssertJ.

## Commands
- Database: cd infra && docker compose --env-file .env up -d db
- Tests: set -a; source infra/.env; set +a; cd backend && ./mvnw -B -q test
- One test class: ./mvnw -Dtest=ClassName test
- Frontend: cd frontend && npm run dev

## Rules
- Never read, print or commit infra/.env or any secret.
- Never edit a merged migration; add a new one in the module's range.
- Branch + pull request. Conventional Commits. Jira keys: SCRUM-5 compliance, SCRUM-7 controls,
  SCRUM-8 policy, SCRUM-9 evidence, SCRUM-10 actions, SCRUM-11 readiness, SCRUM-12 users/access.
- Run the tests before every commit. Never commit on a red test.
- Roles: SECURITY_MANAGER, SECURITY_OFFICER, IT_ADMINISTRATOR, COMPLIANCE_OFFICER,
  INTERNAL_ASSESSOR, EXECUTIVE_REVIEWER.

## Token-saving habits
- Read only the files needed. Use grep and sed -n to look at parts of files.
- Never print whole logs. Use tail -20, or grep "Caused by" in target/surefire-reports.
- Keep answers short: say what changed in 5 lines or fewer.

## UI
- Designs are in Figma file "CogniForge - Business Assurance & Security Readiness Platform (UI)".
  Build one screen at a time, matching the existing pages and components.
