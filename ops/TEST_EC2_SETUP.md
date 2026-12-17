# Test EC2 — functional test of the Java migration (auth-first)

Goal: run the Java service on a throwaway test EC2 against the **TEST** DB/Redis (same values as
application-local.yml), and verify auth works — including real MSG91 OTP (which fails on your
corporate laptop but works from EC2). No ALB needed; hit port 8081 directly from your IP.

---

## 1. Launch the instance
- EC2 → Launch instance → **Amazon Linux 2023**, type **t3.small**, your key pair.
- Security group (inbound) — lock to YOUR IP only:
  - SSH `22` → My IP
  - Custom TCP `8081` → My IP   (so Postman can reach it directly)
- Leave outbound open (default all-traffic egress).

## 2. Allow the EC2 to reach the datastores
- **MongoDB Atlas** → Network Access → add the instance's **public IP** (or 0.0.0.0/0 temporarily for the test).
- **Redis Labs** → the `redis-15875` (TEST) database → allow the instance IP.

## 3. Connect + install Java 17
```
ssh -i <key.pem> ec2-user@<EC2_PUBLIC_IP>
sudo dnf update -y
sudo dnf install java-17-amazon-corretto -y
java -version        # expect 17
```

## 4. App dir + user
```
sudo useradd -m vedicmeet
sudo mkdir -p /opt/vedicmeet
sudo chown -R vedicmeet:vedicmeet /opt/vedicmeet
```

## 5. Build the jar (on your Windows machine)
```
cd new-app-server-java
mvnw clean package -DskipTests
dir target\*.jar        # note the exact jar name
```

## 6. Copy the jar + the TEST config to the EC2
`application-local.yml` is git-ignored and excluded from the jar, so copy it separately:
```
scp -i <key.pem> target\new-app-server-java.jar ec2-user@<EC2_PUBLIC_IP>:/tmp/
scp -i <key.pem> src\main\resources\application-local.yml ec2-user@<EC2_PUBLIC_IP>:/tmp/
```
On the EC2:
```
sudo mv /tmp/new-app-server-java.jar /opt/vedicmeet/
sudo mv /tmp/application-local.yml /opt/vedicmeet/
sudo chown vedicmeet:vedicmeet /opt/vedicmeet/*
```

## 7. Run it (foreground first, to watch the logs)
```
sudo -u vedicmeet java -jar /opt/vedicmeet/new-app-server-java.jar \
  -Dspring.profiles.active=local \
  -Dspring.config.import=file:/opt/vedicmeet/application-local.yml
```
Watch for:
- `The following 1 profile is active: "local"`
- MongoClient connecting to `apps.db2eekd...` (TEST), Redis to `redis-15875...`
- `Started AppServerApplication` on port 8081
- **No** `Unable to connect to Redis` / no Mongo errors.

(Once happy, Ctrl+C and run it as a background service — optional for a quick test.)

## 8. Verify on the box
```
curl http://localhost:8081/actuator/health           # {"status":"UP"}
curl -I http://localhost:8081/swagger-ui/index.html  # 200
```

## 9. Functional auth tests from Postman (against http://<EC2_PUBLIC_IP>:8081)
Run the flows from AUTH_API_TESTING_GUIDE.md. On EC2, MSG91 works, so you can do the *real* OTP path:
1. `POST /v2/auth/send-otp`  `{ "userType":"user", "phone":"<your phone>", "phonePrefix":"+91" }` → 200, SMS arrives.
2. `POST /v2/auth/user/verify-otp` with the real code → token (register first if `isNewUser:true`).
3. `GET /v2/user/available_balance` with `vm-user-auth: <token>` → 200.
4. Authz checks: wrong-role → 200 "Invalid token"; no token → "Authorization token required";
   logout then reuse → 401.
5. Token interop: mint on Node test server, use on this EC2, and vice-versa → both 200.

`writes-enabled` is already `true` in application-local.yml, so register/login/OTP writes work here.

## 10. (Optional) CloudWatch on the test box
Attach an IAM role with `CloudWatchAgentServerPolicy`, install the agent, and apply
`ops/cloudwatch-agent-config.json` (needs the app writing to /var/log/vedicmeet/app.log — the
logback step). Skip if this is just a quick functional check.

## 11. Tear down / next
- When the test passes, you can stop/terminate this instance (it's throwaway).
- For PROD: use application-prod.yml (prod DB/Redis, baked into jar), add the ALB with auth-only
  path routing, the auth-writes gating, logback + CloudWatch — see DEPLOY_EC2_RUNBOOK.md.

## Troubleshooting
- App uses localhost Mongo/Redis → the `-Dspring.config.import` path is wrong or the file didn't copy.
- `Unable to connect to Redis`/Mongo timeout → the EC2 IP isn't in the Atlas/Redis allow-list (step 2).
- `send-otp` 500 → check the log; on EC2 it should NOT be the TLS/PKIX error (that was corporate-laptop only).
- 8081 not reachable from Postman → security group inbound 8081 not open to your IP.
