# Talksy Backend

Spring Boot backend foundation service for the Talksy collaboration platform.

---

## 1. Prerequisites

- **Java**: Java 21 (JDK 21) or higher
- **Maven**: Maven 3.9+ (or use the included `mvnw.cmd` / `mvnw` wrapper)
- **MySQL**: MySQL Server 8.0+ running on port 3306

---

## 2. Local MySQL Database Setup

Log into your local MySQL client or MySQL Workbench and create the database:

```sql
CREATE DATABASE talksy_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

---

## 3. Environment Variables Configuration

The backend uses environment-variable driven configuration (`src/main/resources/application.yml`).
Configure your credentials in Windows PowerShell before running:

```powershell
# Required credentials
$env:DB_HOST="localhost"
$env:DB_PORT="3306"
$env:DB_NAME="talksy_db"
$env:DB_USERNAME="root"
$env:DB_PASSWORD="your_password_here"

# Required for JWT Authentication (at least 32 bytes / 256 bits):
# Generate a cryptographically secure 256-bit base64 secret with PowerShell:
$bytes = [System.Security.Cryptography.RandomNumberGenerator]::GetBytes(32)
$env:JWT_SECRET = [Convert]::ToBase64String($bytes)

# Optional overrides (defaults provided)
$env:SERVER_PORT="8080"
$env:CORS_ALLOWED_ORIGINS="http://localhost:5173"
$env:REFRESH_COOKIE_SECURE="false"  # Set to true in production with HTTPS
```

> **Note**: Never commit sensitive database credentials or passwords to version control. The application reads these from your environment at runtime.

---

## 4. Running the Backend

From the `talksy-backend` directory:

### Using the Maven Wrapper (Recommended):
```powershell
.\mvnw.cmd spring-boot:run
```

### Using Global Maven (if installed on PATH):
```powershell
mvn spring-boot:run
```

### Compiling and Running Tests:
```powershell
.\mvnw.cmd test
```

---

## 5. Testing Database Health

Once started, test the health endpoint:

### Using PowerShell:
```powershell
Invoke-RestMethod -Uri "http://localhost:8080/api/health"
```

### Using curl:
```bash
curl http://localhost:8080/api/health
```

### Expected Healthy Response (HTTP 200 OK):
```json
{
  "status": "UP",
  "database": "UP",
  "timestamp": "2026-10-19T14:30:00Z"
}
```

### Unhealthy Response (HTTP 503 Service Unavailable):
```json
{
  "status": "DOWN",
  "database": "DOWN",
  "error": "Database connectivity verification failed",
  "timestamp": "2026-10-19T14:30:00Z"
}
```

---

## 6. Project and Package Structure

```
talksy-backend/
├── pom.xml                               # Maven project definition (Spring Boot 3.4.3, Java 21)
├── mvnw.cmd                              # Maven Wrapper for Windows
├── mvnw                                  # Maven Wrapper for Unix/macOS
├── .mvn/wrapper/                         # Wrapper configuration and binary
├── .gitignore                            # Java/Maven/local-environment ignore rules
├── README.md                             # Backend documentation
└── src/
    ├── main/
    │   ├── java/com/talksy/
    │   │   ├── TalksyApplication.java    # Spring Boot application entry point
    │   │   ├── config/
    │   │   │   └── WebConfig.java        # Centralized CORS configuration
    │   │   ├── controller/
    │   │   │   └── HealthController.java # Real GET /api/health endpoint
    │   │   ├── dto/
    │   │   │   └── HealthResponse.java   # Health payload DTO
    │   │   ├── entity/                   # JPA entities matching the Flyway schema
    │   │   │   ├── User.java
    │   │   │   ├── Workspace.java
    │   │   │   ├── WorkspaceMembership.java
    │   │   │   ├── Channel.java
    │   │   │   ├── ChannelMembership.java
    │   │   │   ├── ChannelMessage.java
    │   │   │   ├── DirectConversation.java
    │   │   │   ├── DirectConversationMembership.java
    │   │   │   ├── DirectMessage.java
    │   │   │   ├── Task.java
    │   │   │   └── Reminder.java
    │   │   ├── repository/               # Spring Data JPA repositories
    │   │   │   ├── UserRepository.java
    │   │   │   ├── WorkspaceRepository.java
    │   │   │   ├── WorkspaceMembershipRepository.java
    │   │   │   ├── ChannelRepository.java
    │   │   │   ├── ChannelMembershipRepository.java
    │   │   │   ├── ChannelMessageRepository.java
    │   │   │   ├── DirectConversationRepository.java
    │   │   │   ├── DirectConversationMembershipRepository.java
    │   │   │   ├── DirectMessageRepository.java
    │   │   │   ├── TaskRepository.java
    │   │   │   └── ReminderRepository.java
    │   │   └── service/
    │   │       └── DatabaseHealthService.java # Direct JDBC connection check
    │   └── resources/
    │       ├── application.yml           # Environment-variable driven settings
    │       └── db/migration/
    │           └── V1__initial_schema.sql # Core Flyway DDL migration script
    └── test/
        └── java/com/talksy/
            ├── TalksyApplicationTests.java
            └── controller/
                └── HealthControllerTest.java # MockMvc test verifying UP & DOWN flows
```

---

---

## 7. Authentication Endpoints (Phase 3A)

| Method | Endpoint | Description | Access |
|---|---|---|---|
| `POST` | `/api/auth/register` | Register new user + provision workspace + issue tokens | Public |
| `POST` | `/api/auth/login` | Authenticate email/password + issue tokens | Public |
| `POST` | `/api/auth/refresh` | Rotate refresh token (from HttpOnly cookie) + issue access token | Public (Cookie required) |
| `POST` | `/api/auth/logout` | Revoke refresh token + clear cookie | Public |
| `GET` | `/api/auth/me` | Fetch authenticated user profile & workspace | Authenticated (Bearer JWT) |

### Refresh Token Security
- Raw refresh tokens are stored **only** in memory and transmitted via `HttpOnly`, `SameSite=Lax` cookies with `/api/auth` path scope.
- In the database (`refresh_tokens` table via Flyway `V2__refresh_tokens.sql`), only the **SHA-256 hex hash** is persisted.
- **Token Rotation & Replay Revocation**: Every refresh request consumes the existing token and creates a new one in the same rotation lineage (`family_id`). If an already-consumed token is presented (replay attack), the entire lineage is instantly revoked.

---

## 8. Deferred Features (Planned for Subsequent Steps)

- **Frontend Auth Integration (Phase 3B)**: Connect React `AuthContext`, `LoginPage`, and `RegisterPage` to the Spring Boot auth APIs.
- **REST APIs**: Full CRUD operations for Workspaces, Channels, Messaging, and Tasks.
- **Real-Time Communication (Phase 4)**: WebSocket STOMP message brokers.
- **AI Task Extraction Engine (Phase 5)**: Automated conversation ingestion and action item extraction.
