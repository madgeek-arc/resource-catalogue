# Resource Catalogue — Docker Compose

> **This is an example deployment.** The files in this directory are a starting point — review and adjust all configuration, credentials, resource limits, and security settings before using in production.

Runs the full resource-catalogue stack locally or on a server.

## Services

| Service | Image | Port |
|---------|-------|------|
| `backend` | `docker.madgik.di.uoa.gr/resource-catalogue:<tag>` | 8080 (internal) |
| `postgres` | `pgvector/pgvector:pg17` | internal |
| `elasticsearch` | `docker.elastic.co/elasticsearch/elasticsearch:9.4.1` | internal |
| `redis` | `redis:8` | internal |

All services communicate over the internal `rc-net` bridge network. The application is not exposed externally — place a reverse proxy in front if needed.

## Prerequisites

- Docker with the Compose plugin
- Access to `docker.madgik.di.uoa.gr` (or a locally built image — see below)

## Setup

### 1. Environment variables
Copy the example file to the compose directory (needs to be in the same directory as compose.yaml).
```bash
cp compose/.env.example compose/.env
```

Edit `.env` and set passwords for the credentials of the services (postgres, elastic, redis):

```
DB_PASSWORD=<password>          # app user password
POSTGRES_PASSWORD=<password>    # postgres superuser password
ES_PASSWORD=<password>
REDIS_PASSWORD=<password>
```

### 2. Application config
Copy the example file to the compose/config directory.
```bash
cp compose/config/application.properties.example compose/config/application.properties
```

Edit `compose/config/application.properties` and fill in all deployment-specific settings: OAuth credentials, node identity, admins, redirect URLs, resource ID prefixes, service endpoints, API tokens, etc. 

Leave the variable placeholders (`${DB_USER}`, `${DB_PASSWORD}`, `${DB_NAME}`, `${REDIS_PASSWORD}`, and `${ES_PASSWORD}`) in the file as is — these are shared with the other compose services and resolved from `.env`.

### 3. PID config
Copy the example file to the compose/config directory.
```bash
cp compose/config/pid.yaml.example compose/config/pid.yaml
```

Edit `compose/config/pid.yaml` to set the PID issuer URL, credentials (`user`, `user-index`, `password`), and cert paths for each resource type. Place the referenced PEM files in `compose/config/pid_certs/<resource-type>/`. The `config/pid_certs` directory is mounted at `/rc/config/pid_certs` inside the container.

If PID support is not needed, leave `pid.yaml` as-is with empty credentials.

### 4. Onboarding config
Copy the example file to the compose/config directory.
```bash
cp compose/config/onboarding.yaml.example compose/config/onboarding.yaml
```

Edit `compose/config/onboarding.yaml` to choose the onboarding policy (`review-all`, `review-first` or `review-none`) of each resource type. The example contains the bundled defaults, so leaving it unchanged keeps the default behaviour. Every resource type must be set, otherwise the application refuses to start. See the [Onboarding Policy documentation](https://github.com/madgeek-arc/resource-catalogue-docs/blob/master/documentation/onboarding_policy.md) for what each policy does.

> **Upgrading an existing deployment:** `onboarding.yaml` is a required Docker secret, so `docker compose up` fails until the file exists. Copy the example as shown above before upgrading.

> **Note:** The `application.properties`, `pid.yaml` and `onboarding.yaml` files are mounted as Docker secrets and are not exposed as environment variables.

## Running

### With the Makefile (from project root)

> **Note:** Running the `compose.yaml` file pulls the service images if not found locally. The resource-catalogue's image is hosted in `docker.madgik.di.uoa.gr`. Unless you have access to the private registry, the pull will fail. Build the image locally first and then run compose.

```bash
# Build the image (Optional)
make docker-build

# Pull image and start (runs in the foreground) — requires access to the private registry
make compose

# Stop and remove containers
make compose-down
```

### Running the JAR locally (dev workflow)

Use `make run` to run Spring Boot JAR directly on the host. 

By default, it loads the propertiey/env files from the `config` directory.


> **Note:** The `application.properties.example` file uses Docker service names as hostnames (`postgres`, `elasticsearch`, `redis`). These only resolve inside the Docker network — update them to point at your actual running instances.
> 
> For a local setup update the properties:
> 
> ```properties
> registry.datasource.url=jdbc:postgresql://localhost:5432/${DB_NAME}
> registry.elasticsearch.uris=http://localhost:9200
> spring.data.redis.host=localhost
> ```

**To use the compose stack as your infra (postgres, elasticsearch, redis),** you will need to expose their ports to the host. 

Add port mappings to the relevant services in `compose.yaml` before starting the stack:

```yaml
postgres:
  ports:
    - "127.0.0.1:5432:5432"

elasticsearch:
  ports:
    - "127.0.0.1:9200:9200"

redis:
  ports:
    - "127.0.0.1:6379:6379"
```

Start only the infra services, then run the JAR separately:

```bash
docker compose -f compose/compose.yaml up -d postgres elasticsearch redis
make run
```

To apply configuration files from another directory, run:

```bash
make run CONFIG=file:/path/to/application.properties,file:/path/to/pid.yaml,file:/path/to/onboarding.yaml
```

## Directory structure

```
compose/
├── compose.yaml
├── .env                                # local credentials (gitignored)
├── .env.example                        # template — copy to .env
├── config/
│   ├── application.properties          # Spring config with real values (gitignored)
│   ├── application.properties.example  # template — copy to application.properties
│   ├── pid.yaml                        # PID issuer config (gitignored)
│   ├── pid.yaml.example                # template — copy to pid.yaml
│   ├── onboarding.yaml                 # onboarding policy per resource type (gitignored)
│   ├── onboarding.yaml.example         # template — copy to onboarding.yaml
│   └── pid_certs/                      # PEM certificates for PID auth
└── postgres/
    └── init/
        └── 01-init-db.sh               # Creates app DB user and extensions on first run
```

## Notes

- Postgres data, Elasticsearch indices, and Redis snapshots are persisted in named Docker volumes (`rc-postgres-data`, `rc-elastic-data`, `rc-redis-data`). To **remove all data** run: `docker compose down -v`.
- The postgres init script runs _only once_ (on a fresh volume). Altering the application db, user or password in a second run will have no effect. To re-run it, you have to remove the `rc-postgres-data` volume first (essentially deleting the database).
- `application.properties` is mounted as a Docker secret (file-based, not an environment variable). Its contents are not visible via `docker inspect`.
