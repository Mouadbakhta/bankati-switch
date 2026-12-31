# CARTATI : issuer-service

Service de la banque émettrice, celle du porteur de la carte (port 8085). Projet Maven autonome : il n'est pas un module du `pom.xml` de la racine.

## Ce que fait le service

- Porteurs, comptes et grand livre (versements, provisions, captures, remboursements).
- Cartes classiques, prépayées et virtuelles. Le PAN est chiffré en base, le CVV et les OTP sont hachés.
- Décision d'autorisation demandée par le switch, idempotente sur le `transactionId`.
- 3D Secure simplifié : un OTP pour les paiements `ECOMMERCE`.
- Reversals reçus par HTTP ou par Kafka (`payment.reversal`), avec un accusé sur `payment.status`.
- Réconciliation des fichiers de compensation du switch (`clearing.file.ready`).

Les classes partagées (montants, erreurs, sécurité, outbox Kafka) sont dans `com.cartati.issuer.common`.

## Prérequis

JDK 21, Docker avec Docker Compose, `openssl`. Toutes les commandes se lancent depuis la racine du dépôt.

## Démarrer en local

### 1. Configurer

```bash
cp issuer-service/.env.example issuer-service/.env
```

Remplir les secrets dans `.env` (ce fichier n'est jamais commité) :

| Variable | Valeur |
| --- | --- |
| `DB_PASSWORD` | Mot de passe local, au choix |
| `PAN_ENCRYPTION_KEY`, `PAN_HMAC_KEY` | Deux clés différentes : `openssl rand -base64 32` |
| `CARTATI_SECURITY_JWT_JWKSETURI` ou `CARTATI_SECURITY_JWT_PUBLICKEY` | De quoi vérifier les JWT |

Sans clé PAN ou sans moyen de vérifier les JWT, le service refuse de démarrer.

Pour travailler sans user-service, créer une paire de clés hors du dépôt, puis copier la clé publique, sur une ligne, dans `CARTATI_SECURITY_JWT_PUBLICKEY` :

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out ~/issuer-dev-private.pem
openssl pkey -in ~/issuer-dev-private.pem -pubout -outform DER | base64 -w0
```

Le JWT doit être signé en RS256, avec le claim `roles` (`ADMIN`, `AGENT`, `CLIENT` ou `SERVICE`) et `sub` égal à l'UUID de l'utilisateur, ou au nom du service pour `SERVICE`.

### 2. Lancer PostgreSQL et Kafka

```bash
docker compose -f issuer-service/docker-compose.yml up -d --wait
```

PostgreSQL écoute sur le port 15436 et Kafka sur le port 9092.

### 3. Lancer le service

```bash
set -a; . issuer-service/.env; set +a
./mvnw -f issuer-service/pom.xml spring-boot:run
```

- Santé : <http://localhost:8085/actuator/health>
- Swagger : <http://localhost:8085/swagger-ui.html>
- Métriques : <http://localhost:8085/actuator/prometheus>

Tout le reste demande un JWT.

### 4. Arrêter

```bash
docker compose -f issuer-service/docker-compose.yml stop
```

Les données restent dans les volumes Docker.

## Eureka

`EUREKA_ENABLED=false` (valeur de `.env.example`) démarre le service sans Eureka. `SWITCH_URL` et `TOKEN_SERVICE_URL` doivent alors être des adresses directes. Avec Eureka, retirer ces deux variables et renseigner `EUREKA_URL`.

## Tests

Tests unitaires, sans Docker :

```bash
./mvnw -f issuer-service/pom.xml test -Dtest='!*IntegrationTest,!*ContractTest,!IssuerServiceApplicationTest'
```

Tous les tests. Docker est nécessaire : Testcontainers lance PostgreSQL et Kafka.

```bash
./mvnw -f issuer-service/pom.xml test
```

Avec peu de mémoire, lancer les tests d'intégration par groupes :

```bash
./mvnw -f issuer-service/pom.xml test -DargLine=-Xmx512m -Dtest='Refund*,Reversal*,!*Kafka*'
./mvnw -f issuer-service/pom.xml test -DargLine=-Xmx512m -Dtest='*Kafka*'
```

Les tests qui valident les échanges contre `issuer.yaml`, `switch.yaml` et `events.yaml` sont désactivés (`@Disabled`) : ces fichiers ne sont pas dans le dépôt.

## Image Docker

```bash
docker build -t cartati/issuer-service issuer-service
```
