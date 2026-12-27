# Bankati Switch — CARTATI

Service de commutation bancaire de l'équipe B. Il constitue le point de passage entre l'acquéreur (équipe A) et l'émetteur (équipe C). Le dépôt contient le service Switch et le squelette du futur service Token.

Les contrats d'échange sont décrits dans [CARTATI_Contrats_ABC_v1.0.md](CARTATI_Contrats_ABC_v1.0.md).

## Prérequis

- JDK 21
- Docker et Docker Compose
- Git
- Accès aux dépendances Maven et à l'image Docker PostgreSQL lors du premier lancement

Le Maven Wrapper fournit Maven 3.9.9. Une installation globale de Maven n'est pas nécessaire.

### Technologies

| Composant | Version ou rôle |
| --- | --- |
| Java | 21 |
| Spring Boot | 3.3.5 |
| Spring Cloud | 2023.0.3 |
| PostgreSQL | 16 |
| Flyway | Migrations SQL versionnées |
| Spring Data JPA | Accès à la base de données |
| Spring Boot Actuator | Surveillance de l'état du service |
| JUnit 5 et Testcontainers | Tests d'intégration |

## Configuration locale

Depuis la racine du dépôt, vérifier Java et le Maven Wrapper.

```bash
java -version
./mvnw --version
docker compose version
```

Créer le fichier `.env` à partir du modèle s'il n'existe pas encore.

```bash
test -f .env || cp .env.example .env
```

Renseigner un mot de passe local dans le fichier `.env`. Le modèle et Docker Compose doivent utiliser les mêmes variables.

| Variable | Valeur locale attendue |
| --- | --- |
| `POSTGRES_DB` | `bankati_switch` |
| `DB_URL` | `jdbc:postgresql://localhost:5433/bankati_switch` |
| `DB_USERNAME` | `cardflow` |
| `DB_PASSWORD` | Mot de passe local à définir |

Docker Compose doit initialiser PostgreSQL avec `POSTGRES_DB`, `DB_USERNAME` et `DB_PASSWORD` (respectivement mappées vers `POSTGRES_DB`, `POSTGRES_USER` et `POSTGRES_PASSWORD` du conteneur). Si une ancienne configuration Compose utilise encore les variables distinctes `POSTGRES_USER` et `POSTGRES_PASSWORD` dans le fichier `.env`, aligner les variables ou mettre à jour le mappage avant le démarrage.

Le pilote JDBC utilise le port hôte 5433 et le conteneur PostgreSQL écoute sur le port 5432.

Ne jamais commiter le fichier `.env` ni des secrets. Si le mot de passe contient des caractères spéciaux interprétés par le shell, utiliser une valeur correctement protégée par des quotes simples et compatible avec la syntaxe du fichier `.env`.

## Démarrer PostgreSQL

Depuis la racine du dépôt :

```bash
docker compose config --quiet
docker compose up -d postgres
docker compose ps
docker compose exec postgres pg_isready -U cardflow -d bankati_switch
```

Le service PostgreSQL doit accepter les connexions avant le démarrage de Spring Boot.

Le volume Docker conserve les données entre les redémarrages. Les variables d'initialisation PostgreSQL ne modifient pas une base ou un utilisateur déjà créés dans un volume existant. Ne pas supprimer le volume pour corriger une configuration.

## Démarrer Switch Service

Sous Bash, exporter les variables d'environnement pour le processus Java, puis lancer le module avec le profil local.

```bash
set -a
source .env
set +a
./mvnw -pl switch-service spring-boot:run -Dspring-boot.run.profiles=local
```

Depuis IntelliJ IDEA, sélectionner le JDK 21, la classe `com.cardflow.switchservice.SwitchApplication`, le profil `local` et renseigner les mêmes variables d'environnement dans la configuration de lancement.

| Service | Adresse locale |
| --- | --- |
| Switch Service | http://localhost:8083 |
| Actuator Health | http://localhost:8083/actuator/health |
| PostgreSQL | localhost:5433 |

Les services des équipes A et C ne sont pas nécessaires pour vérifier le démarrage du Switch.

## Vérifications manuelles

Ouvrir un second terminal et vérifier la santé de l'application.

```bash
curl --fail --silent --show-error http://localhost:8083/actuator/health
```

Résultat attendu :

```json
{"status":"UP"}
```

Vérifier la base et les migrations Flyway.

```bash
docker compose exec postgres psql -U cardflow -d bankati_switch -c "SELECT current_database(), current_user;"
docker compose exec postgres psql -U cardflow -d bankati_switch -c "SELECT to_regclass('public.switch_transaction') AS transaction_table;"
docker compose exec postgres psql -U cardflow -d bankati_switch -c "SELECT installed_rank, version, description, success, checksum FROM flyway_schema_history ORDER BY installed_rank;"
```

La migration initiale `V1__init_schema.sql` doit apparaître dans l'historique avec la version `1` et `success = true`. Elle crée la table `switch_transaction`.

Pour vérifier le redémarrage, arrêter uniquement Spring Boot avec `Ctrl+C`, conserver PostgreSQL en fonctionnement et relancer le service. Réexécuter les requêtes SQL. La ligne V1 et son checksum doivent rester identiques. Flyway ne doit pas réappliquer V1. Lorsque le schéma évoluera, ajouter de nouvelles migrations SQL plutôt que modifier une migration déjà appliquée.

## Tests automatisés

La classe `SwitchApplicationTest` utilise JUnit 5 et Testcontainers avec PostgreSQL 16. Elle démarre un conteneur de test indépendant de la base locale, applique Flyway et lance Spring Boot sur un port HTTP aléatoire.

Les tests vérifient :

- Le démarrage du contexte Spring et la connexion à la base de test.
- La présence de la table `switch_transaction` et le succès de V1.
- La réponse HTTP 200 de l'endpoint Actuator avec le statut `UP`.

Docker doit être démarré. Il n'est pas nécessaire de démarrer PostgreSQL avec Docker Compose pour ces tests. Les identifiants du conteneur de test sont distincts de ceux du fichier `.env`.

```bash
./mvnw -pl switch-service -am test
```

Pour vérifier l'ensemble du projet, y compris la compilation et le packaging :

```bash
./mvnw clean verify
```

Résultat attendu : les trois tests de démarrage passent, aucune erreur et `BUILD SUCCESS`. Les résultats sont disponibles sous `switch-service/target/surefire-reports/`. Répéter cette commande depuis un clone propre pour vérifier la reproductibilité du build.

## Arrêter l'environnement local

Arrêter le processus Spring Boot avec `Ctrl+C`, puis arrêter les conteneurs locaux.

```bash
docker compose down
```

Cette commande conserve le volume PostgreSQL.

## Organisation du développement

Les tickets de l'équipe B sont suivis dans le [projet Team B](https://github.com/users/Mouadbakhta/projects/1). Chaque fonctionnalité est développée sur une branche dédiée, testée et intégrée par pull request.

Les opérations de paiement, le routage et la tokenisation sont implémentés progressivement selon les tickets du projet.
