# Empire International — Deployment Guide (Ubuntu 24 Server)

## Prerequisites

```bash
sudo apt update && sudo apt upgrade -y
sudo apt install -y openjdk-21-jre mysql-server nginx unzip curl wget
```

---

## 1. MySQL Setup

```bash
sudo systemctl start mysql
sudo systemctl enable mysql
sudo mysql_secure_installation

sudo mysql -u root -p <<EOF
CREATE DATABASE empire_investments CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER 'empire_user'@'localhost' IDENTIFIED BY 'STRONG_PASSWORD_HERE';
GRANT ALL PRIVILEGES ON empire_investments.* TO 'empire_user'@'localhost';
FLUSH PRIVILEGES;
EOF
```

---

## 2. GeoIP Database (optional — for visitor location tracking)

```bash
# Register free at https://www.maxmind.com/en/geolite2/signup
# Download GeoLite2-City.mmdb and place it at:
sudo mkdir -p /opt/empire/geoip
sudo cp GeoLite2-City.mmdb /opt/empire/geoip/
```

---

## 3. Deploy the JAR

```bash
sudo mkdir -p /opt/empire
sudo cp empire-investments-1.0.0.jar /opt/empire/
sudo mkdir -p /opt/empire/uploads
sudo chown -R empire:empire /opt/empire   # adjust user
```

Create environment config:

```bash
sudo nano /opt/empire/application.properties
```

```properties
# Override production settings
spring.datasource.url=jdbc:mysql://localhost:3306/empire_investments?useSSL=true&serverTimezone=UTC
spring.datasource.username=empire_user
spring.datasource.password=STRONG_PASSWORD_HERE

app.jwt.secret=REPLACE_WITH_64_CHAR_RANDOM_SECRET_KEY_HERE_VERY_LONG_AND_SECURE
app.upload.dir=/opt/empire/uploads
app.base-url=https://yourdomain.com
app.geoip.db-path=/opt/empire/geoip/GeoLite2-City.mmdb
```

---

## 4. Systemd Service

```bash
sudo nano /etc/systemd/system/empire-investments.service
```

```ini
[Unit]
Description=Empire International Application
After=network.target mysql.service

[Service]
Type=simple
User=ubuntu
WorkingDirectory=/opt/empire
ExecStart=/usr/bin/java -Xms256m -Xmx512m \
  -jar /opt/empire/empire-investments-1.0.0.jar \
  --spring.config.additional-location=file:/opt/empire/application.properties
Restart=always
RestartSec=10
StandardOutput=journal
StandardError=journal
SyslogIdentifier=empire-investments

[Install]
WantedBy=multi-user.target
```

```bash
sudo systemctl daemon-reload
sudo systemctl enable empire-investments
sudo systemctl start empire-investments
sudo systemctl status empire-investments
```

---

## 5. Nginx Reverse Proxy (HTTPS)

```bash
sudo apt install -y certbot python3-certbot-nginx
sudo nano /etc/nginx/sites-available/empire-investments
```

```nginx
server {
    listen 80;
    server_name yourdomain.com www.yourdomain.com;
    return 301 https://$host$request_uri;
}

server {
    listen 443 ssl;
    server_name yourdomain.com www.yourdomain.com;

    ssl_certificate /etc/letsencrypt/live/yourdomain.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/yourdomain.com/privkey.pem;

    client_max_body_size 15M;

    location / {
        proxy_pass http://localhost:8080;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
    }
}
```

```bash
sudo ln -s /etc/nginx/sites-available/empire-investments /etc/nginx/sites-enabled/
sudo nginx -t
sudo systemctl restart nginx
sudo certbot --nginx -d yourdomain.com -d www.yourdomain.com
```

---

## 6. Seed Initial Admin User

After first boot, run the seed SQL:

```bash
mysql -u empire_user -p empire_investments < /path/to/backend/src/main/resources/data.sql
```

Default credentials:
- **Username**: `superadmin`
- **Password**: `Admin@1234!`

**Change this immediately after first login at `/admin/users`.**

---

## 7. Health Check

```bash
curl http://localhost:8080/actuator/health
# Expected: {"status":"UP"}
```

---

## Environment Variables Reference

| Variable | Description | Default |
|---|---|---|
| `DB_USERNAME` | MySQL username | `empire_user` |
| `DB_PASSWORD` | MySQL password | (required) |
| `JWT_SECRET` | JWT signing secret (64+ chars) | (required) |
| `UPLOAD_DIR` | File upload directory | `./uploads` |
| `BASE_URL` | Public URL for uploaded files | `http://localhost:8080` |
| `GEOIP_DB_PATH` | Path to GeoLite2-City.mmdb | (empty = disabled) |

---

## Updating

```bash
# On dev machine:
./build.sh
scp dist/empire-investments-1.0.0.jar ubuntu@yourserver:/opt/empire/

# On server:
sudo systemctl restart empire-investments
```
