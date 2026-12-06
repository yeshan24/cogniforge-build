# CogniForge

Business Assurance and Security Readiness Platform: a web app that helps small and medium
organizations prepare for ISO/IEC 27001 audits.

## Stack
- Frontend: React, TypeScript, Vite, Tailwind CSS
- Backend: Java 21, Spring Boot, Spring Security, Flyway
- Database: PostgreSQL 16
- Infrastructure: Docker Compose, GitHub Actions

## Run it locally
1. Copy `infra/.env.example` to `infra/.env` and set real values.
2. Start the database: `cd infra && docker compose --env-file .env up -d db`
3. Backend: `cd backend && ./mvnw spring-boot:run`
4. Frontend: `cd frontend && npm install && npm run dev`

## Demo logins (dev only)
With the backend running on localhost, run `bash infra/demo/activate-demo-users.sh` in Git Bash
(needs Python 3). It asks for an IT_ADMINISTRATOR email and password, then one demo password
(12+ characters, used for every demo user). It makes sure each of the six roles has a user that can
sign in with that password, inviting and activating missing ones through the API, and prints a table
of email and role. Seeded users from `infra/demo/seed-demo.sql` have no password and the API cannot
set one, so on a fresh database each role gets a `demo.<role>@demo.example.com` user instead.
The script refuses non-localhost URLs (`API_URL` overrides the default `http://localhost:8080`),
prints no passwords or tokens, and is safe to run again with the same demo password.

## Working rules
- Never push to `main`. Create a branch, then open a pull request.
- Commit messages follow Conventional Commits, for example `feat(auth): add login endpoint`.
- Every pull request needs one approving review.
