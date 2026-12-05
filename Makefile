.PHONY: certs test build up down logs

certs:
	sh infra/certs/generate-certs.sh infra/certs/generated

test:
	./gradlew test

build:
	./gradlew build
	cd web && npm run build

up:
	docker compose up --build -d

down:
	docker compose down -v

logs:
	docker compose logs -f fleet-service parcel-hub-service web
