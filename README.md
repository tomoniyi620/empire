# Empire Investments Int'l — Full Stack Application

A complete website + CMS + analytics platform built with:
- **Frontend**: Next.js 14 (React, TypeScript, Tailwind CSS)
- **Backend**: Spring Boot 3.2 (Java 21, Spring Security, JPA)
- **Database**: MySQL 8
- **Auth**: JWT (role-based: ADMIN, SUPER_ADMIN)
- **Tests**: Cypress E2E

## Project Structure

```
empireInvestment/
├── frontend/           Next.js app (public site + admin dashboard)
├── backend/            Spring Boot app (REST API + static file serving)
├── build.sh            Single-command build → produces one JAR
├── docker-compose.dev.yml  Local MySQL for development
└── DEPLOY.md           Ubuntu 24 server deployment guide
```

## Quick Start (Development)

### 1. Start MySQL
```bash
docker-compose -f docker-compose.dev.yml up -d
```

### 2. Start the backend
```bash
cd backend
mvn spring-boot:run
```
The API runs at `http://localhost:8080/api`

### 3. Start the frontend
```bash
cd frontend
npm install
npm run dev
```
The site runs at `http://localhost:3000` (proxies API to :8080)

### 4. Seed the database
```bash
mysql -u empire_user -p empire_investments < backend/src/main/resources/data.sql
```

Default admin: `superadmin` / `Admin@1234!`

---

## Build Single JAR (Production)

```bash
./build.sh
# Output: dist/empire-investments-1.0.0.jar
```

Run it:
```bash
java -jar dist/empire-investments-1.0.0.jar \
  --spring.datasource.password=YOUR_DB_PASS \
  --app.jwt.secret=YOUR_64_CHAR_SECRET
```

---

## Cypress Tests

```bash
cd frontend

# Interactive
npm run cypress:open

# Headless (CI)
npm run cypress:run
```

> **Note**: Requires the full app (backend + frontend) running at port 8080.

---

## Admin Features

| Feature | Path | Access |
|---|---|---|
| Dashboard + stats | `/admin` | Admin, Super Admin |
| Content Editor | `/admin/content` | Admin, Super Admin |
| Portfolio Manager | `/admin/portfolio` | Admin, Super Admin |
| Media Library | `/admin/media` | Admin, Super Admin |
| Analytics + Map | `/admin/analytics` | Admin, Super Admin |
| User Management | `/admin/users` | **Super Admin only** |
| Activity Logs | `/admin/users` (Activity tab) | **Super Admin only** |

---

## Suggested Future Features

- **Spring Boot Rate Limiting** — `spring-boot-starter-bucket4j` or custom filter
- **Email notifications** — Spring Mail + contact form submission alerts
- **Two-factor authentication** — TOTP for admin logins
- **Audit log export** — CSV/PDF export of activity logs
- **SEO Sitemap** — Auto-generated sitemap.xml from content
- **Backup/Restore** — Admin UI to export/import site content as JSON
- **Multi-language** — i18n content management
- **Blog/News** — CMS-managed news posts with categories and tags
