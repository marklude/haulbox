#!/usr/bin/env sh
set -eu

CERT_DIR="${1:-./infra/certs/generated}"
mkdir -p "$CERT_DIR"

if [ -f "$CERT_DIR/ca.crt" ] && [ -f "$CERT_DIR/fleet-service.crt" ] && [ -f "$CERT_DIR/parcel-hub-service.crt" ]; then
  echo "mTLS certificates already exist in $CERT_DIR"
  exit 0
fi

echo "Generating HaulBox Root CA and mTLS service certificates in $CERT_DIR ..."

# 1. Root CA
openssl req -x509 -newkey rsa:4096 -days 365 -nodes \
  -keyout "$CERT_DIR/ca.key" \
  -out "$CERT_DIR/ca.crt" \
  -subj "/CN=HaulBox-Internal-CA/O=HaulBox"

generate_service_cert() {
  SERVICE_NAME="$1"
  cat > "$CERT_DIR/${SERVICE_NAME}.ext" <<EOF
authorityKeyIdentifier=keyid,issuer
basicConstraints=CA:FALSE
keyUsage = digitalSignature, keyEncipherment
extendedKeyUsage = serverAuth, clientAuth
subjectAltName = DNS:${SERVICE_NAME},DNS:localhost,IP:127.0.0.1
EOF

  openssl req -newkey rsa:2048 -nodes \
    -keyout "$CERT_DIR/${SERVICE_NAME}.raw.key" \
    -out "$CERT_DIR/${SERVICE_NAME}.csr" \
    -subj "/CN=${SERVICE_NAME}/O=HaulBox"

  openssl x509 -req -in "$CERT_DIR/${SERVICE_NAME}.csr" \
    -CA "$CERT_DIR/ca.crt" -CAkey "$CERT_DIR/ca.key" -CAcreateserial \
    -out "$CERT_DIR/${SERVICE_NAME}.crt" -days 365 \
    -extfile "$CERT_DIR/${SERVICE_NAME}.ext"

  # Convert private key to PKCS8 format required by Netty gRPC SslContext
  openssl pkcs8 -topk8 -inform PEM -outform PEM -nocrypt \
    -in "$CERT_DIR/${SERVICE_NAME}.raw.key" \
    -out "$CERT_DIR/${SERVICE_NAME}.key"

  rm -f "$CERT_DIR/${SERVICE_NAME}.raw.key" "$CERT_DIR/${SERVICE_NAME}.csr" "$CERT_DIR/${SERVICE_NAME}.ext"
}

generate_service_cert "fleet-service"
generate_service_cert "parcel-hub-service"
chmod 644 "$CERT_DIR"/*.crt "$CERT_DIR"/*.key

echo "mTLS certificates generated successfully."
