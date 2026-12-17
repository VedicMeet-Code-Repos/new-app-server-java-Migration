# VedicMeet Java Migration — Deploy & Test Runbook (EC2)

Scope of this first shipment: **authentication + authorization (user & consultant login) first**, as a
strangler service running beside Node. All other code (consultation calls/sessions, payments, admin
writes, crons, sockets) ships in the repo but stays **gated OFF** until separately verified.

---

## 0. PM status summary (what to tell the product manager)

- Auth/authz code is **complete and verified** end-to-end (token interop both directions, role
  enforcement, revocation, device limit) — ready to deploy behind a flag.
- The **consultation module (calls/sessions/waitlist/settlement) is coded and present** but **NOT yet
  verified** — it stays switched OFF in this release. It is the highest-risk (money + real-time) part
  and gets its own verification + shadow phase next.
- **Payments** now live as a **separate Node microservice** — the Java payment code stays in the repo,
  untouched and gated OFF; it is not used by this release.
- Deploy path: new Git repo → build jar → **TEST EC2** (smoke test) → **PROD EC2** (canary), with the
  gateway able to instantly route auth back to Node (rollback).

---

## 1. Before you push the repo (checklist)

- [ ] `.gitignore` excludes `application-local.yml`, `.env`, `target/` (it does) — **no real secrets in git**.
- [ ] Remove the temporary `[MSG91 DEBUG]` logging in `Msg91OtpProvider` before prod.
- [ ] Confirm Swagger renders locally at `/swagger-ui/index.html` (done).
- [ ] `mvnw clean package` builds green and tests pass.
- [ ] Decide the auth-write gating (see §5, the critical switch note).

## 2. What the EC2 instance needs

- Amazon Linux 2023 / Ubuntu, **Java 17** installed.
- Outbound network to: **MongoDB Atlas** (27017), **Redis Labs** (15875), **MSG91** (443),
  **AWS S3**, and the **chat server**. (On EC2 there is no corporate MITM proxy, so the MSG91 TLS
  error you saw locally will not occur.)
- An **IAM role** attached to the instance with `CloudWatchAgentServerPolicy` (for logs/metrics).
- Security group: inbound only from the **ALB** (not the whole internet) on the app port (8081).
- A non-root user `vedicmeet`, app jar at `/opt/vedicmeet/new-app-server-java.jar`.
- Secrets file `/etc/vedicmeet/appserver.env` (chmod 600) — see §3.

## 3. Production secrets (env file, NOT in git)

`/etc/vedicmeet/appserver.env`:
```
SPRING_PROFILES_ACTIVE=prod
MONGO_URI=<prod mongo uri>
REDIS_HOST=<prod redis host>
REDIS_PORT=<port>
REDIS_PASSWORD=<password>
JWT_SECRET=<prod JWT secret, MUST equal Node prod>
CRYPTO_SECRET_KEY=<prod crypto-js key, MUST equal Node prod>
MSG91_ENABLED=true
MSG91_AUTH_KEY=<prod key>
MSG91_TEMPLATE_ID=<prod template>
AWS_ACCESS_KEY=<...>   # or better: instance IAM role
AWS_SECRET_KEY=<...>
AWS_S3_BUCKET=<...>
AWS_REGION=ap-south-1
CHAT_SERVER_URL=<prod chat url>
# Keep everything else OFF:
MIGRATION_WRITES_ENABLED=false
CALL_EXECUTION_ENABLED=false
SOCKET_ENABLED=false
CRON_ENABLED=false
PAYOUT_EXECUTION_ENABLED=false
LIVEKIT_ENABLED=false
FCM_ENABLED=false
APNS_VOIP_ENABLED=false
```
> Better than putting secrets in a file: store them in **AWS Secrets Manager / SSM Parameter Store**
> and load at boot. Prefer the instance **IAM role** for AWS keys instead of AWS_ACCESS/SECRET.

## 4. CloudWatch (files provided in this ops/ folder)

1. Install the CloudWatch agent, copy `ops/cloudwatch-agent-config.json` to
   `/opt/aws/amazon-cloudwatch-agent/etc/`, then start it:
   ```
   sudo /opt/aws/amazon-cloudwatch-agent/bin/amazon-cloudwatch-agent-ctl \
     -a fetch-config -m ec2 -c file:/opt/aws/amazon-cloudwatch-agent/etc/cloudwatch-agent-config.json -s
   ```
   This ships `/var/log/vedicmeet/app.log` to log group `/vedicmeet/new-app-server-java` and sends
   CPU/mem/disk metrics under namespace `VedicMeet/AppServer`.
2. **App must write to that log file.** Add a `logback-spring.xml` with a RollingFileAppender to
   `/var/log/vedicmeet/app.log` (keep the existing correlationId pattern). See the Copilot prompt below.
3. Recommended **alarms** (create in CloudWatch → notify an SNS topic):
   - 5xx rate high, p95 latency high, health check failing, instance CPU/mem high.
   - Auth-specific: spike in `401`/"Invalid token" rate (catches a bad JWT_SECRET or clock skew).

## 5. CRITICAL — the write switch (must decide before enabling auth in prod)

`MIGRATION_WRITES_ENABLED` is a **single global flag** applied to EVERY `@MigrationWrite` route
(auth AND payments AND calls…). If you turn it on to allow real logins, you also un-gate everything
else. To ship auth-only safely, do **one** of:
- **(a)** Add an independent `vedicmeet.auth.writes-enabled` flag so auth mutations enable without the
  global switch (recommended — Copilot prompt below), or
- **(b)** Put the **ALB/gateway** in front so only `/v2/auth/**` and `/v2/admin/auth/**` reach Java;
  everything else keeps going to Node. Even if other writes are un-gated, they get no traffic.
Do both for defence in depth.

## 6. Deploy order

1. **TEST EC2**: deploy jar, `SPRING_PROFILES_ACTIVE=prod` but pointing at TEST DB/Redis; own
   CloudWatch log group + alarms.
2. Run the **auth smoke tests** (see AUTH_API_TESTING_GUIDE.md): token interop, login/verify,
   wrong-role, revocation, device limit. Confirm MSG91 send/verify works here (real phone).
3. ALB health check → `GET /v2/health` on the target group.
4. **PROD EC2**: promote the *same* artifact with prod config. Enable auth on `/v2` at the ALB for a
   small canary, watch CloudWatch (401 rate, 5xx, latency), then widen.
5. **Rollback**: point the auth ALB rule back to Node — instant, no redeploy.

## 7. What remains for you to deploy & test (summary)

- [ ] Independent auth-write flag OR ALB auth-only routing (§5).
- [ ] `logback-spring.xml` writing to `/var/log/vedicmeet/app.log`.
- [ ] `application-prod.yml` reading all secrets from env / Secrets Manager (no secrets in git).
- [ ] Remove `[MSG91 DEBUG]` logging.
- [ ] MSG91 real send/verify test on TEST EC2.
- [ ] ALB + target group + `/v2/health` check; security group locked to ALB.
- [ ] CloudWatch agent + alarms (files here).
- [ ] Auth smoke tests green on TEST EC2, then canary on PROD.
- [ ] Keep consultation/calls/payments/crons/sockets OFF (not part of this release).

---

## Copilot prompts

**Auth-first gating + prod profile + logback:**
```
In new-app-server-java, prepare an AUTH-FIRST prod shipment without removing other code.
1. Add flag vedicmeet.auth.writes-enabled (default false); make the auth mutating routes honour it OR
   the global MIGRATION_WRITES_ENABLED, so auth can be enabled in prod without un-gating payments/calls.
2. Add application-prod.yml reading ALL secrets from env vars (MONGO_URI, REDIS_*, JWT_SECRET,
   CRYPTO_SECRET_KEY, MSG91_*, AWS_*, CHAT_SERVER_URL); keep call/socket/cron/payout/livekit/fcm/apns OFF.
3. Add logback-spring.xml: RollingFileAppender to /var/log/vedicmeet/app.log, keep the correlationId
   pattern, console appender for local.
4. Remove the temporary [MSG91 DEBUG] logging from Msg91OtpProvider.
5. Do NOT modify or remove the payment code or any other module. Build must stay green; do not commit.
Report the files changed.
```
