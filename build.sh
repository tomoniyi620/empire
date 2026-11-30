#!/usr/bin/env bash
# ============================================================
# Empire Investments - Build Script
# Produces a single empire-investments-1.0.0.jar
# ============================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
FRONTEND_DIR="$SCRIPT_DIR/frontend"
BACKEND_DIR="$SCRIPT_DIR/backend"
JAR_NAME="investments-1.0.0.jar"
OUTPUT_DIR="$SCRIPT_DIR/dist"

echo "============================================"
echo "  Empire Investments Build"
echo "============================================"

# --- 1. Frontend build ---
echo ""
echo "[1/3] Building Next.js frontend..."
cd "$FRONTEND_DIR"
npm install --silent
npm run build
echo "✅ Frontend built: $FRONTEND_DIR/out"

# --- 2. Copy frontend static files to Spring Boot resources ---
echo ""
echo "[2/3] Copying frontend to backend resources..."
rm -rf "$BACKEND_DIR/src/main/resources/static"
mkdir -p "$BACKEND_DIR/src/main/resources/static"
cp -r "$FRONTEND_DIR/out/." "$BACKEND_DIR/src/main/resources/static/"
echo "✅ Frontend copied to backend/src/main/resources/static/"

# --- 3. Build Spring Boot JAR ---
echo ""
echo "[3/3] Building Spring Boot JAR..."
cd "$BACKEND_DIR"
mvn clean package -DskipTests -q
mkdir -p "$OUTPUT_DIR"
cp "target/$JAR_NAME" "$OUTPUT_DIR/$JAR_NAME"
echo "✅ JAR built: $OUTPUT_DIR/$JAR_NAME"

echo ""
echo "============================================"
echo "  BUILD COMPLETE"
echo "  Output: dist/$JAR_NAME"
echo "============================================"
echo ""
echo "  To run:"
echo "  java -jar dist/$JAR_NAME \\"
echo "    --spring.datasource.password=YOUR_DB_PASS \\"
echo "    --app.jwt.secret=YOUR_JWT_SECRET"
echo ""
