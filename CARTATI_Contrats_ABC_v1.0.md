# CARTATI — Contrats d'échange entre A (Acquirer), B (Switch) et C (Issuer)

**Version : 1.0** · Rédigé par l'équipe B, mandatée par les équipes A et C pour définir ces contrats · 17 décembre 2026
**Destinataires : équipes A, B, C et encadrant** · Ticket : T01 (#1, dépôt `bankati-switch`)

> **Ce document est la référence unique des échanges entre A (Acquirer), B (Switch) et C (Issuer).** Chaque équipe implémente exactement ce qui est écrit ici. Les specs OpenAPI et la description des événements en sont tirées ; elles sont versionnées avec le tag `contracts-v1.0.0` et soumises à la validation de l'encadrant (CDC §5, section 14).
> Tout changement après cette version passe par la procédure de la section 12.

## Sommaire

1. Objectif, périmètre et marche à suivre
2. Conventions communes
3. En-têtes HTTP : `Idempotency-Key`, `Idempotent-Replayed`, `X-Correlation-Id`
4. Énumérations : statuts, canaux, codes de refus
5. Contrat A ↔ B (Acquirer / Switch)
6. Contrat B ↔ C (Switch / Issuer)
7. Contrat du Token Service
8. Événements Kafka : `payment.reversal`, `payment.status`, `clearing.file.ready`
9. Compensation et réconciliation
10. Erreurs : format et catalogue
11. Délais, nouvelles tentatives et règles de sécurité
12. Versionnage et changement de contrat
13. Règles arrêtées
14. Scénarios d'acceptation et validation par l'encadrant
15. Annexe : diagrammes de séquence

---

## 1. Objectif, périmètre et marche à suivre

### 1.1 Ce que ce document définit

| # | Objet | Section |
|---|---|---|
| 1 | Contrats d'échange A ↔ B et B ↔ C (autorisation, OTP, capture, annulation, remboursement, statut) | 5, 6 |
| 2 | Contrat du Token Service | 7 |
| 3 | Événements `payment.reversal`, `payment.status`, `clearing.file.ready` (et l'acquittement de reversal) | 8 |
| 4 | Formats de requêtes, de réponses et d'erreurs | 5 à 10 |
| 5 | En-têtes `Idempotency-Key`, `Idempotent-Replayed`, `X-Correlation-Id` | 3 |
| 6 | Validation par l'encadrant et procédure de changement | 12, 14 |

### 1.2 Specs et propriétaire

Le Guide prévoit 4 specs OpenAPI et les événements dans `cartati-socle/contracts/`. Toutes sont rédigées par l'équipe B à partir de ce document.

| Fichier | Décrit | Rédigé par | Implémenté par |
|---|---|---|---|
| `switch-service.yaml` | API du switch appelée par A | B | B (serveur), A (client) |
| `issuer-service.yaml` | API de l'émetteur appelée par le switch | B | C (serveur), B (client) |
| `token-service.yaml` | API du Token Service | B | B (serveur), B et C (clients) |
| `events.md` (ou AsyncAPI) | Événements Kafka | B | Producteurs et consommateurs de la section 8 |
| `acquirer-service.yaml` | API propre à A (commerçants, sessions) | A | A. Aucun échange A ↔ B ou B ↔ C n'en dépend |

### 1.3 Ce que chaque équipe implémente

| Équipe | Obligations issues de ce contrat |
|---|---|
| **A (Acquirer)** | Générer le `transactionId` et l'envoyer en `Idempotency-Key` · appeler les endpoints de la section 5 · afficher « en attente » sur `EN_ATTENTE`, jamais « accepté » · confirmer l'OTP · capturer, annuler et rembourser avec un `operationId` · consommer `payment.status` et relire le statut par `GET` · *(bonus)* lire le QR et le transmettre dans `wallet` |
| **B (Switch)** | API du switch (section 5) · routage par BIN, anti-fraude, journal · client HTTP vers C avec timeout 5 s · reversal par outbox + Kafka · Token Service (section 7) · compensation (section 9) · mode panne |
| **C (Issuer)** | API de l'émetteur (section 6) · idempotence sur `transactionId` · OTP · consommer `payment.reversal`, poser la pierre tombale, publier `payment.reversal.ack` · consommer `clearing.file.ready` et réconcilier · API de résultats de réconciliation · fournir ses plages de BIN · *(bonus)* appeler le Token Service |

### 1.4 Marche à suivre pour chaque équipe

1. Lire les sections 2 à 4 (communes) puis la section de sa propre équipe.
2. Implémenter les endpoints et événements avec les **chemins, champs et codes exacts** de ce document.
3. Écrire les stubs WireMock des deux autres équipes à partir des exemples JSON.
4. Écrire les tests de contrat dans la CI (section 12.3) : une rupture de contrat bloque le pipeline.
5. Passer les scénarios d'acceptation de la section 14.
6. Référencer le ticket dans chaque branche, commit et pull request.

---

## 2. Conventions communes

Ces règles reprennent le CDC §5 ; elles s'appliquent à **tous** les messages (HTTP et Kafka).

| Sujet | Règle |
|---|---|
| Montant | **Entier en centimes** : `2500` = 25,00 MAD. Jamais de décimal : `12.5` → erreur 400 `INVALID_AMOUNT`. Code Java : `BigDecimal`/`Money`. Base : `BIGINT` |
| Devise | `"MAD"` (seule devise du projet ; champ conservé pour l'évolution) |
| Identifiant de transaction | `transactionId` = **UUID v4 généré par A**, transmis **inchangé** par B jusqu'à C, présent dans tous les logs et traces |
| Dates | ISO 8601 en UTC avec `Z` : `2026-12-16T10:15:30Z` |
| JSON | `camelCase`, UTF-8. Un récepteur **ignore** les champs qu'il ne connaît pas |
| Valeurs nulles | Un champ optionnel absent ou `null` est équivalent |
| PAN | Complet **uniquement** dans la demande d'autorisation (A → B → C), jamais stocké ni journalisé par A ni par B. Ailleurs : masqué `453210******1234` |
| CVV, OTP | Jamais stockés en clair, jamais dans les logs |
| Format des erreurs | `ProblemDetail` (section 10) |
| Identifiants de service Eureka | `ACQUIRER-SERVICE`, `SWITCH-SERVICE`, `TOKEN-SERVICE`, `ISSUER-SERVICE` |

---

## 3. En-têtes HTTP

### 3.1 `Idempotency-Key`

| | |
|---|---|
| Rôle | Garantir qu'une même demande reçue deux fois ne produit **qu'un seul** effet (un débit, un reversal, un remboursement) |
| Sens | Posé par l'**appelant**, vérifié par chaque **serveur** à chaque saut (A→B puis B→C) |
| Valeur | UUID. Pour l'autorisation et l'OTP : **= `transactionId`**. Pour capture, annulation, remboursement : **= `operationId`** (UUID généré par A pour chaque opération) |
| Obligatoire | Sur tous les `POST` qui changent un état. Absent → 400 `IDEMPOTENCY_KEY_MISSING` |
| Routes `GET` | Non utilisé |

**Comportement exigé du serveur** (chaque équipe l'implémente avec une **contrainte d'unicité en base**, pas avec un simple « existe déjà ? ») :

| Cas | Réponse |
|---|---|
| Première réception | Traitement normal ; la réponse est **stockée** |
| Même clé, **même corps** | La réponse stockée est **rejouée** à l'identique (même code HTTP, même corps) avec `Idempotent-Replayed: true` |
| Même clé, **corps différent** | 409 `IDEMPOTENCY_KEY_REUSED` (comparaison par empreinte du corps) |
| Même clé, première demande **encore en cours** | 409 `REQUEST_IN_PROGRESS` avec `Retry-After: 1` ; l'appelant relit le statut ou réessaie |

Le corps « même » s'entend hors champs de transport : seule l'empreinte des champs métier compte.

### 3.2 `Idempotent-Replayed`

| | |
|---|---|
| Rôle | Indiquer qu'une réponse est un **rejeu** d'une réponse déjà calculée |
| Sens | Posé par le **serveur** dans la réponse |
| Valeur | `true` uniquement quand il y a rejeu. **Absent** sinon (pas de `false`) |
| Utilité | L'appelant et les tests savent qu'aucun nouveau traitement n'a eu lieu |

### 3.3 `X-Correlation-Id`

| | |
|---|---|
| Rôle | Relier tous les logs d'une même requête à travers les services |
| Origine | Généré par la **gateway** si absent (le socle contient déjà un `CorrelationIdFilter`) ; sinon repris tel quel |
| Valeur | UUID. **Différent** de `transactionId` : plusieurs requêtes (autorisation, OTP, capture) d'une même transaction ont chacune leur `X-Correlation-Id` |
| Règle | Chaque service **propage** l'en-tête dans tous ses appels sortants, le **renvoie** dans la réponse, l'inscrit dans les logs (MDC) et, pour Kafka, le copie dans le champ `correlationId` de l'enveloppe |
| Logs | Chaque ligne porte `tx=<transactionId>` **et** le `X-Correlation-Id` |

### 3.4 Autres en-têtes

| En-tête | Rôle |
|---|---|
| `Retry-After` | Secondes à attendre après un 409 `REQUEST_IN_PROGRESS` ou un 429/503 |
| `traceparent` | Contexte de trace W3C, propagé pour le suivi de bout en bout dans Jaeger |
| `X-Client-Id` | Identifiant du service appelant : `ACQUIRER-SERVICE`, `SWITCH-SERVICE`, `TOKEN-SERVICE` ou `ISSUER-SERVICE`. Appels **de service à service** uniquement (D8) |
| `X-Client-Secret` | Secret du service appelant (variable d'environnement `<SERVICE>_CLIENT_SECRET`, jamais dans le code). Absent ou invalide → 401 `UNAUTHENTICATED` |

---

## 4. Énumérations

### 4.1 Statuts de transaction (CDC)

`EN_ATTENTE` · `AUTORISEE` · `REFUSEE` · `ANNULEE` · `CAPTUREE` · `REMBOURSEE`

| De | Vers | Déclencheur |
|---|---|---|
| `EN_ATTENTE` | `AUTORISEE` | Émetteur autorise (après OTP en e-commerce) |
| `EN_ATTENTE` | `REFUSEE` | Émetteur refuse, ou 3 OTP faux |
| `EN_ATTENTE` | `ANNULEE` | Reversal après timeout : la réponse de l'émetteur n'est jamais arrivée (D1) |
| `AUTORISEE` | `CAPTUREE` | Capture par le commerçant |
| `AUTORISEE` | `ANNULEE` | Annulation par le commerçant (provision libérée) |
| `CAPTUREE` | `REMBOURSEE` | Remboursement (voir D2 pour le partiel) |

Toute autre transition est refusée : 409 `ILLEGAL_TRANSITION`. Chaque équipe applique `TransactionStatus.canTransitionTo` de `cartati-commons` ; **aucune équipe ne redéfinit l'enum**.

### 4.2 Canaux

| Valeur | Sens | OTP |
|---|---|---|
| `POS` | Terminal du commerçant, carte saisie | Non |
| `ECOMMERCE` | Boutique en ligne | **Oui**, chez l'émetteur |
| `WALLET` | Portefeuille mobile, paiement par QR (bonus) | Non |

### 4.3 Codes de refus (`declineCode`)

Sept codes du CDC :

`SOLDE_INSUFFISANT` · `CARTE_BLOQUEE` · `CARTE_EXPIREE` · `PLAFOND_DEPASSE` · `OTP_INVALIDE` · `FRAUDE_SUSPECTEE` · `BANQUE_INDISPONIBLE`

| Code | Posé par | Quand |
|---|---|---|
| `SOLDE_INSUFFISANT`, `CARTE_BLOQUEE`, `CARTE_EXPIREE`, `PLAFOND_DEPASSE` | C | Décision d'autorisation |
| `OTP_INVALIDE` | C | 3 mauvais codes, ou code expiré |
| `FRAUDE_SUSPECTEE` | B | Règle anti-fraude du switch (montant, vélocité, pays) |
| `BANQUE_INDISPONIBLE` | B | Circuit ouvert ou panne de l'émetteur (refus immédiat) |

**Codes ajoutés (D3)** — absents du CDC, applicables par les trois équipes :

| Code | Posé par | Quand |
|---|---|---|
| `BIN_INCONNU` | B | Aucun émetteur ne correspond au BIN |
| `TOKEN_INVALIDE` | B | Token ou cryptogramme invalide, expiré, révoqué ou rejoué (détail dans `declineDetail`) |

Le champ optionnel `declineDetail` (chaîne libre, **informatif, jamais utilisé pour la logique**) précise le motif : `CRYPTOGRAM_INVALID`, `TOKEN_REPLAYED`, `TOKEN_EXPIRED`, etc. Les fronts s'appuient sur `declineCode` pour traduire en français.

### 4.4 Raisons d'attente (`pendingReason`)

| Valeur | Sens |
|---|---|
| `OTP_REQUIRED` | L'émetteur attend le code OTP du porteur (e-commerce) |
| `ISSUER_TIMEOUT` | Pas de réponse de l'émetteur à temps : un reversal est lancé |

> **Règle essentielle :** un timeout n'est **jamais** un refus ni une autorisation. Le statut reste `EN_ATTENTE` jusqu'au résultat du reversal. A n'affiche jamais « accepté » par défaut.

### 4.5 Résultat vs erreur

Un refus bancaire n'est **pas** une erreur HTTP. Quand le switch ou l'émetteur a décidé, la réponse est un **HTTP 200** avec `status = REFUSEE` et un `declineCode`. Les codes HTTP 4xx/5xx servent aux erreurs de requête et de système (section 10).

---

## 5. Contrat A ↔ B (Acquirer → Switch)

Base : `SWITCH-SERVICE`, préfixe `/api/switch`. Ces chemins sont définitifs (D14).

| Opération | Méthode et chemin | `Idempotency-Key` |
|---|---|---|
| Demande d'autorisation | `POST /api/switch/authorizations` | `transactionId` |
| Confirmation OTP | `POST /api/switch/authorizations/{transactionId}/otp` | `transactionId` |
| Capture | `POST /api/switch/authorizations/{transactionId}/capture` | `operationId` |
| Annulation | `POST /api/switch/authorizations/{transactionId}/cancel` | `operationId` |
| Remboursement | `POST /api/switch/authorizations/{transactionId}/refunds` | `operationId` |
| Lecture du statut | `GET /api/switch/authorizations/{transactionId}` | — |

### 5.1 Demande d'autorisation

**Requête**

| Champ | Type | Obl. | Règle |
|---|---|---|---|
| `transactionId` | UUID | oui | Généré par A. Identique à l'en-tête `Idempotency-Key` |
| `channel` | enum | oui | `POS` \| `ECOMMERCE` \| `WALLET` |
| `amount` | entier | oui | Centimes, `> 0` |
| `currency` | chaîne | oui | `"MAD"` |
| `merchant.merchantId` | chaîne | oui | Ex. `M-000123` |
| `merchant.country` | chaîne | oui | ISO 3166-1 alpha-2, ex. `MA` |
| `merchant.categoryCode` | chaîne | oui | 4 chiffres, ex. `5411` |
| `card` | objet | **un des deux** | Obligatoire si `channel` ≠ `WALLET` |
| `card.pan` | chaîne | si `card` | 13 à 19 chiffres, clé de Luhn valide |
| `card.expiryMonth` | entier | si `card` | 1 à 12 |
| `card.expiryYear` | entier | si `card` | Quatre chiffres, ex. `2028` |
| `card.cvv` | chaîne | si `ECOMMERCE` | 3 ou 4 chiffres. Facultatif en `POS` (D12) |
| `wallet` | objet | **un des deux** | Obligatoire si `channel = WALLET` |
| `wallet.token` | chaîne | si `wallet` | Token reçu du QR |
| `wallet.cryptogram` | chaîne | si `wallet` | Cryptogramme reçu du QR |
| `wallet.atc` | entier | si `wallet` | Compteur reçu du QR |
| `requestedAt` | date-heure | oui | UTC |

Règle : **exactement un** des blocs `card` ou `wallet`, cohérent avec `channel`, sinon 400 `INVALID_REQUEST`.

```json
{
  "transactionId": "3f8e1c52-7b0a-4d19-9f64-2a5b8c1d0e77",
  "channel": "ECOMMERCE",
  "amount": 2500,
  "currency": "MAD",
  "merchant": { "merchantId": "M-000123", "country": "MA", "categoryCode": "5411" },
  "card": { "pan": "4532101234561234", "expiryMonth": 12, "expiryYear": 2028, "cvv": "123" },
  "requestedAt": "2026-12-16T10:15:30Z"
}
```

**Réponse 200** (forme commune à toutes les réponses de décision, A ← B et B ← C)

| Champ | Type | Règle |
|---|---|---|
| `transactionId` | UUID | Identique à la requête |
| `status` | enum | `AUTORISEE` \| `REFUSEE` \| `EN_ATTENTE` |
| `declineCode` | enum ou `null` | Renseigné **si et seulement si** `status = REFUSEE` |
| `declineDetail` | chaîne ou `null` | Informatif |
| `pendingReason` | enum ou `null` | Renseigné **si et seulement si** `status = EN_ATTENTE` |
| `otpAttemptsRemaining` | entier ou `null` | Présent quand `pendingReason = OTP_REQUIRED` |
| `maskedPan` | chaîne | `453210******1234` |
| `issuerId` | chaîne ou `null` | Ex. `BANK_C` ; `null` si BIN inconnu |
| `decidedAt` | date-heure | UTC |

```json
{ "transactionId": "3f8e1c52-7b0a-4d19-9f64-2a5b8c1d0e77", "status": "EN_ATTENTE",
  "declineCode": null, "declineDetail": null, "pendingReason": "OTP_REQUIRED",
  "otpAttemptsRemaining": 3, "maskedPan": "453210******1234", "issuerId": "BANK_C",
  "decidedAt": "2026-12-16T10:15:31Z" }
```

Chaque propriétaire de spec fournit un exemple pour : accepté, **chacun** des 9 refus, attente OTP, timeout, rejeu (`Idempotent-Replayed: true`).

### 5.2 Confirmation OTP

`POST /api/switch/authorizations/{transactionId}/otp`

```json
{ "otp": "123456" }
```

| Résultat | Réponse |
|---|---|
| Code correct | `status = AUTORISEE` |
| Code faux, essais restants | `status = EN_ATTENTE`, `pendingReason = OTP_REQUIRED`, `otpAttemptsRemaining` décrémenté |
| 3e code faux, ou code expiré | `status = REFUSEE`, `declineCode = OTP_INVALIDE` |

L'état « attente OTP » **vit chez C** (D7). Le switch ne lance **aucun reversal** pendant l'attente OTP : ce n'est pas un timeout d'émetteur. L'OTP n'apparaît dans aucun log.

### 5.3 Capture, annulation, remboursement

| Opération | Corps | Pré-condition |
|---|---|---|
| Capture | `{ "operationId": "uuid", "amount": 2500 }` | Statut `AUTORISEE`. **Capture totale uniquement** : `amount` = montant autorisé (D2) |
| Annulation | `{ "operationId": "uuid" }` | Statut `AUTORISEE` ; libère la provision chez C |
| Remboursement | `{ "operationId": "uuid", "amount": 3000, "reason": "Article retourné" }` | Statut `CAPTUREE` ; `amount` ≤ restant remboursable |

**Réponse 200 (opérations)**

| Champ | Type | Règle |
|---|---|---|
| `transactionId` | UUID | |
| `operationId` | UUID | |
| `operationType` | enum | `CAPTURE` \| `CANCEL` \| `REFUND` |
| `status` | enum | Statut de la transaction après l'opération |
| `declineCode` | enum ou `null` | Si l'opération est refusée par C |
| `capturedAmount` | entier | Centimes |
| `refundedAmount` | entier | Centimes, cumul |
| `processedAt` | date-heure | UTC |

Un remboursement supérieur au restant : 409 `REFUND_EXCEEDS_REMAINING`. Statut après un remboursement **partiel** (D2) : la transaction reste `CAPTUREE` tant que `refundedAmount < capturedAmount`, puis passe `REMBOURSEE`.

### 5.4 Lecture du statut

`GET /api/switch/authorizations/{transactionId}` → même forme que 5.1 (réponse), plus `capturedAmount` et `refundedAmount`. 404 `TRANSACTION_NOT_FOUND` si inconnue du switch.
A utilise cet endpoint pour reprendre les paiements restés `EN_ATTENTE` (Guide : A interroge périodiquement le switch).

### 5.5 Ce que A doit respecter

- Générer un `transactionId` unique et le réutiliser pour **tout** rejeu de la même demande (jamais un nouvel identifiant pour « réessayer »).
- Ne jamais traiter un `EN_ATTENTE` comme accepté.
- Après un timeout côté A (15 s) : lire le statut par `GET`, ne pas renvoyer une nouvelle autorisation avec un autre identifiant.
- Ne jamais écrire PAN, CVV ou OTP dans un log.

---

## 6. Contrat B ↔ C (Switch → Issuer)

Base : `ISSUER-SERVICE`, préfixe `/api/issuer`. Appelé **uniquement** par le switch pour ces opérations.

| Opération | Méthode et chemin |
|---|---|
| Autorisation | `POST /api/issuer/authorizations` |
| OTP | `POST /api/issuer/authorizations/{transactionId}/otp` |
| Capture | `POST /api/issuer/authorizations/{transactionId}/capture` |
| Annulation | `POST /api/issuer/authorizations/{transactionId}/cancel` |
| Remboursement | `POST /api/issuer/authorizations/{transactionId}/refunds` |
| Statut | `GET /api/issuer/authorizations/{transactionId}` |

### 6.1 Requête d'autorisation B → C

Même corps que 5.1, avec ces différences :

| Différence | Détail |
|---|---|
| `transactionId` | **Inchangé** |
| `card` ou `cardRef` | **Exactement un.** `card` pour `POS`/`ECOMMERCE`. Pour `WALLET`, après résolution du token, B envoie `cardRef` (référence de carte chez C, D9) |
| `wallet` | **Jamais** transmis à C |
| `issuerId` | Ajouté par B après routage par BIN |

```json
{
  "transactionId": "3f8e1c52-7b0a-4d19-9f64-2a5b8c1d0e77",
  "channel": "WALLET",
  "amount": 8750,
  "currency": "MAD",
  "merchant": { "merchantId": "M-000123", "country": "MA", "categoryCode": "5411" },
  "cardRef": "cr_9a41d2f0",
  "issuerId": "BANK_C",
  "requestedAt": "2026-12-16T10:20:00Z"
}
```

### 6.2 Réponse C → B

Même forme que la réponse 5.1. C est la **seule** équipe à décider d'une autorisation ou d'un refus bancaire. Le switch ne vérifie ni solde ni plafond.

Règles pour C :
- **Idempotence sur `transactionId`** : la même demande reçue deux fois (y compris par la panne `DUPLICATE_MESSAGE` injectée par l'enseignant) produit **un seul** débit et la même réponse.
- Protection du solde et des provisions contre les accès simultanés (UPDATE conditionnel ou verrou).
- OTP : seulement si `channel = ECOMMERCE`.
- Un montant décimal est refusé (400).

### 6.3 Capture, annulation, remboursement B → C

Mêmes corps et mêmes réponses que 5.3. `Idempotency-Key = operationId`.

### 6.4 Reversal

Par **événement Kafka** (section 8), pas par HTTP.

---

## 7. Contrat du Token Service (bonus du CDC)

> La tokenisation est un **bonus** dans le CDC. Ce contrat est défini dès maintenant pour que A et C sachent quoi attendre ; son implémentation est livrée après le chemin obligatoire (voir 13, D10). Principe : **le vrai numéro de carte ne va jamais sur le téléphone** ; le QR contient un token et un cryptogramme à usage unique.

Base : `TOKEN-SERVICE`, préfixe `/api/token`.

### 7.1 Qui appelle quoi (D10)

| Appelant | Endpoints | Raison |
|---|---|---|
| `issuer-service` (C), pour le compte du porteur authentifié | provisionner, générer un QR, révoquer | L'identité du porteur est vérifiée chez C |
| `switch-service` (B) | vérifier | Seul le switch vérifie et consomme un cryptogramme |
| Fronts, A | **Aucun appel direct** | A transmet simplement le contenu du QR au switch |

Aucune route publique de la gateway vers `token-service`.

### 7.2 Provisionner un token

`POST /api/token/tokens` — appelé par C quand le porteur ajoute une carte au portefeuille.

| Champ | Type | Règle |
|---|---|---|
| `issuerId` | chaîne | Ex. `BANK_C` |
| `cardRef` | chaîne | Référence de carte chez C (D9) |
| `bin` | chaîne | 6 premiers chiffres, utilisés pour le routage |
| `last4` | chaîne | 4 derniers chiffres |
| `cardholderRef` | chaîne | Référence du porteur chez C |

Réponse 201 : `{ "token": "tok_…", "status": "ACTIVE", "createdAt": "…" }`.
Statuts d'un token : `ACTIVE`, `REVOKED`, `EXPIRED`.
Le Token Service ne stocke **jamais** le PAN (D9) : seulement `cardRef`, le BIN et les 4 derniers chiffres.

### 7.3 Générer le contenu d'un QR

`POST /api/token/tokens/{token}/payment-payloads` — appelé par C quand le porteur saisit un montant.

Requête : `{ "amount": 8750, "currency": "MAD" }`

Réponse 201 :

```json
{ "token": "tok_7c2e9a", "cryptogram": "Qm9p…", "atc": 3,
  "amount": 8750, "currency": "MAD",
  "issuedAt": "2026-12-16T10:19:40Z", "expiresAt": "2026-12-16T10:20:40Z" }
```

- Validité **60 secondes** (Guide).
- Le cryptogramme est un **HMAC à usage unique, lié au montant et au compteur `atc`**.
- Contenu du QR : le JSON ci-dessus (champs `token`, `cryptogram`, `atc`, `amount`, `currency`, `expiresAt`), encodé en base64url. A le lit à la caméra ou par collage et en extrait `wallet.token`, `wallet.cryptogram` et `wallet.atc`, et **le montant du terminal doit correspondre** au montant du QR.

### 7.4 Vérifier un token (switch uniquement)

`POST /api/token/verify` — appelé par B pendant une autorisation `WALLET`.

Requête : `{ "token": "…", "cryptogram": "…", "atc": 3, "amount": 8750, "currency": "MAD" }`

Réponse 200 :

| Champ | Type | Règle |
|---|---|---|
| `result` | enum | `VALID` \| `UNKNOWN_TOKEN` \| `TOKEN_REVOKED` \| `TOKEN_EXPIRED` \| `CRYPTOGRAM_INVALID` \| `AMOUNT_MISMATCH` \| `REPLAYED` \| `QR_EXPIRED` |
| `issuerId` | chaîne ou `null` | Si `VALID` |
| `cardRef` | chaîne ou `null` | Si `VALID` |
| `bin`, `last4` | chaîne ou `null` | Si `VALID` |

**Consommation atomique :** un `VALID` **consomme** le cryptogramme. Une seconde vérification du même cryptogramme renvoie `REPLAYED`. La consommation est atomique en base (contrainte d'unicité sur le couple `token` + `atc`), y compris en cas d'appels simultanés. C'est ce qui garantit « le même QR présenté deux fois est refusé ».

Tout résultat autre que `VALID` → le switch répond à A : `status = REFUSEE`, `declineCode = TOKEN_INVALIDE`, `declineDetail = <result>`.

### 7.5 Révoquer un token

`POST /api/token/tokens/{token}/revoke` — appelé par C (porteur qui retire la carte du portefeuille, ou opposition). Réponse 200 `{ "token", "status": "REVOKED" }`. Idempotent.

---

## 8. Événements Kafka

### 8.1 Règles communes

| Sujet | Règle |
|---|---|
| Sérialisation | JSON |
| Enveloppe | Voir 8.2 |
| Clé de partition | **`transactionId`** : l'ordre des événements d'une même transaction est garanti. `clearing.file.ready` utilise `fileId` |
| Producteur | `acks=all`, idempotent ; **outbox transactionnelle** : l'écriture en base et la publication sont atomiques |
| Livraison | Au moins une fois : les doublons sont normaux |
| Consommateurs | **Idempotents** (table `processed_events`) |
| Échecs | 3 tentatives avec attente croissante, puis topic de lettres mortes `<topic>.DLT` |
| Groupes de consommateurs | Un par service : `acquirer-service`, `switch-service`, `issuer-service` |
| Données sensibles | Aucun PAN complet, CVV ni OTP dans un événement |

### 8.2 Enveloppe

| Champ | Type | Règle |
|---|---|---|
| `eventId` | UUID | Unique par publication |
| `eventType` | chaîne | Nom du type, voir ci-dessous |
| `schemaVersion` | entier | Commence à `1` |
| `transactionId` | UUID ou `null` | `null` pour un événement qui ne concerne pas une transaction |
| `correlationId` | UUID ou `null` | Copie de `X-Correlation-Id` |
| `occurredAt` | date-heure | UTC |
| `payload` | objet | Spécifique à l'événement |

### 8.3 Récapitulatif

| Topic | Producteur | Consommateur | Quand |
|---|---|---|---|
| `payment.reversal` | B | C | Timeout émetteur : annuler l'autorisation éventuelle |
| `payment.reversal.ack` | C | B | C acquitte le reversal (D5) |
| `payment.status` | B | A | Le statut final d'une transaction restée `EN_ATTENTE` est connu |
| `clearing.file.ready` | B | C | Un fichier de compensation est prêt |

### 8.4 `payment.reversal` (B → C)

```json
{
  "eventId": "b2a1…", "eventType": "PAYMENT_REVERSAL_REQUESTED", "schemaVersion": 1,
  "transactionId": "3f8e1c52-7b0a-4d19-9f64-2a5b8c1d0e77",
  "correlationId": "9d0c…", "occurredAt": "2026-12-16T10:15:41Z",
  "payload": { "reversalId": "c7e4…", "amount": 2500, "currency": "MAD",
               "issuerId": "BANK_C", "reason": "ISSUER_TIMEOUT" }
}
```

Règles :
- **`reversalId` est l'identifiant d'idempotence.** B republie jusqu'à l'acquittement avec le **même** `reversalId` ; C déduplique sur `reversalId` (pas sur `eventId`).
- C ne rembourse jamais deux fois : un reversal rejoué ne produit pas un second effet.

Comportement de C (D6) :

| Situation chez C | Action | `result` de l'acquittement |
|---|---|---|
| Autorisation `AUTORISEE` non capturée | Libérer la provision, passer `ANNULEE` | `REVERSED` |
| Aucune autorisation reçue (le reversal arrive en premier) | Poser une **« pierre tombale »** : toute autorisation tardive pour ce `transactionId` est refusée | `TOMBSTONED` |
| Autorisation déjà refusée ou sans effet | Rien | `NOTHING_TO_REVERSE` |
| Déjà `CAPTUREE` | Ne pas annuler ; alerte | `NOT_REVERSIBLE` |

### 8.5 `payment.reversal.ack` (C → B) (D5)

```json
{
  "eventId": "e91c…", "eventType": "PAYMENT_REVERSAL_ACKNOWLEDGED", "schemaVersion": 1,
  "transactionId": "3f8e…", "correlationId": "9d0c…", "occurredAt": "2026-12-16T10:15:43Z",
  "payload": { "reversalId": "c7e4…", "result": "REVERSED" }
}
```

À la réception, B passe la transaction à `ANNULEE`, marque « reversal acquitté » dans son journal et publie `payment.status`. Sans acquittement, B republie périodiquement (le Guide parle de reprises jusqu'à acquittement).

### 8.6 `payment.status` (B → A)

```json
{
  "eventId": "f03a…", "eventType": "PAYMENT_STATUS_CHANGED", "schemaVersion": 1,
  "transactionId": "3f8e…", "correlationId": "9d0c…", "occurredAt": "2026-12-16T10:15:44Z",
  "payload": { "status": "ANNULEE", "declineCode": null, "pendingReason": null,
               "issuerId": "BANK_C", "capturedAmount": 0, "refundedAmount": 0 }
}
```

Règles pour A : mettre à jour le paiement local **seulement si la transition est autorisée** (4.1) ; un événement rejoué ou en retard ne doit pas faire revenir un statut en arrière. A conserve en plus son polling par `GET` (5.4) comme filet de sécurité.

### 8.7 `clearing.file.ready` (B → C)

```json
{
  "eventId": "7aa0…", "eventType": "CLEARING_FILE_READY", "schemaVersion": 1,
  "transactionId": null, "correlationId": null, "occurredAt": "2026-12-16T23:59:30Z",
  "payload": { "fileId": "5d1b…", "issuerId": "BANK_C", "businessDate": "2026-12-16",
               "fileName": "compensation-BANK_C-2026-12-16-1.csv",
               "transactionCount": 42, "totalCapturedAmount": 135000, "totalRefundedAmount": 3000,
               "downloadPath": "/api/switch/clearing/files/5d1b…/content" }
}
```

À la réception, C télécharge le fichier et lance automatiquement sa réconciliation (la réconciliation reste aussi déclenchable à la main). Même événement reçu deux fois : un seul traitement (déduplication sur `fileId`).

---

## 9. Compensation et réconciliation

### 9.1 API du switch (compensation)

| Opération | Chemin | Rôle requis |
|---|---|---|
| Produire un fichier | `POST /api/switch/clearing/files` `{ "businessDate": "2026-12-16", "issuerId": "BANK_C" }` | ADMIN |
| Lister les fichiers | `GET /api/switch/clearing/files` | ADMIN |
| Télécharger | `GET /api/switch/clearing/files/{fileId}/content` | ADMIN, ou service `issuer-service` |

### 9.2 Format du fichier CSV (D11)

Séparateur `;`, UTF-8, une ligne par enregistrement, **aucun PAN complet**, montants en centimes, dates en ISO 8601 UTC.

| Ligne | Colonnes |
|---|---|
| `H` (en-tête, une fois) | `H;fileId;issuerId;businessDate;generatedAt` |
| `D` (détail, une par opération) | `D;operationType;transactionId;operationId;maskedPan;amount;currency;operationDate` |
| `T` (pied, une fois) | `T;recordCount;totalCapture;totalRefund;checksum` |

- `operationType` = `CAPTURE` ou `REFUND`. Pour `CAPTURE`, `operationId` est celui de la capture ; pour `REFUND`, c'est le `refundId`.
- `checksum` : SHA-256 des lignes `D`, calculé par B, vérifié par C.

```
H;5d1b…;BANK_C;2026-12-16;2026-12-16T23:59:30Z
D;CAPTURE;3f8e…;a1c2…;453210******1234;9000;MAD;2026-12-16T10:30:00Z
D;REFUND;3f8e…;b7d4…;453210******1234;3000;MAD;2026-12-16T11:05:00Z
T;2;9000;3000;c0ffee…
```

### 9.3 Règles de sélection (D11)

| Règle | Détail |
|---|---|
| Jour | Jour **UTC** de `operationDate` (minuit UTC, pas heure du Maroc) |
| Éligible | Opérations `CAPTURE` et `REFUND` réussies |
| Exclu | `REFUSEE`, `ANNULEE`, `EN_ATTENTE`, et les autorisations non capturées |
| Unicité | Une opération n'est compensée **qu'une seule fois** ; régénérer le fichier ne double rien |
| Nom | `compensation-<issuerId>-<date>-<n>.csv` |

### 9.4 Réconciliation chez C

C compare le fichier à ses propres écritures. Types d'écart (Guide) : `MANQUANT_CHEZ_EMETTEUR`, `MANQUANT_DANS_FICHIER`, `MONTANT_DIFFERENT`.

API de résultats exposée par C (lue par la console du switch, D11) :

| Opération | Chemin | Rôle |
|---|---|---|
| Lancer à la main | `POST /api/issuer/reconciliations` `{ "fileId": "…" }` | ADMIN |
| Lister | `GET /api/issuer/reconciliations` | ADMIN |
| Détail | `GET /api/issuer/reconciliations/{id}` | ADMIN |

Détail : `status` (`EN_COURS`, `TERMINEE`, `ECHEC`), totaux du fichier et de l'émetteur, liste d'écarts `{ type, transactionId, fileAmount, issuerAmount }`.

---

## 10. Erreurs

### 10.1 Format `ProblemDetail`

```json
{
  "type": "about:blank",
  "title": "Montant invalide",
  "status": 400,
  "detail": "amount doit être un entier en centimes",
  "code": "INVALID_AMOUNT",
  "transactionId": "3f8e1c52-7b0a-4d19-9f64-2a5b8c1d0e77",
  "correlationId": "9d0c…"
}
```

Le champ **`code` est stable** : on ne change jamais son sens. Les fronts s'appuient dessus, pas sur `detail`.

### 10.2 Codes HTTP

| HTTP | Quand |
|---|---|
| 200 | Décision rendue (y compris `REFUSEE` et `EN_ATTENTE`) et rejeu d'une réponse |
| 400 | Requête invalide |
| 401 | Non authentifié |
| 403 | Rôle insuffisant |
| 404 | Transaction ou ressource inconnue |
| 409 | Conflit : clé d'idempotence, transition illégale, remboursement excessif |
| 429 | Limite de débit (gateway) |
| 503 | Service surchargé ou indisponible (pas pour un refus bancaire) |

> Quand le switch ne peut pas joindre l'émetteur, il ne répond **pas** 5xx à A : il répond **200** `REFUSEE` / `BANQUE_INDISPONIBLE` (circuit ouvert) ou **200** `EN_ATTENTE` / `ISSUER_TIMEOUT` (pas de réponse à temps).

### 10.3 Catalogue des `code` d'erreur

| Code | HTTP | Sens |
|---|---|---|
| `INVALID_REQUEST` | 400 | Corps incomplet, incohérent (ex. `card` ET `wallet`) |
| `INVALID_AMOUNT` | 400 | Montant non entier, négatif ou nul |
| `INVALID_CARD` | 400 | Clé de Luhn ou date d'expiration invalides |
| `UNSUPPORTED_CHANNEL` | 400 | Canal inconnu |
| `IDEMPOTENCY_KEY_MISSING` | 400 | En-tête absent |
| `IDEMPOTENCY_KEY_REUSED` | 409 | Même clé, corps différent |
| `REQUEST_IN_PROGRESS` | 409 | Même clé, première demande encore en cours |
| `ILLEGAL_TRANSITION` | 409 | Transition de statut interdite |
| `REFUND_EXCEEDS_REMAINING` | 409 | Remboursement au-delà du restant |
| `TRANSACTION_NOT_FOUND` | 404 | |
| `UNAUTHENTICATED` | 401 | |
| `FORBIDDEN` | 403 | |
| `INTERNAL_ERROR` | 500/503 | Erreur interne, sans détail technique |

---

## 11. Délais, nouvelles tentatives et sécurité

### 11.1 Budgets de temps (Guide)

| Appel | Délai maximum |
|---|---|
| front → A | 15 s |
| A → B | 10 s |
| B → C | 5 s |

Le délai de B vers C est strictement inférieur à celui de A vers B : sinon A abandonne avant que B ait pu conclure. Chaque client HTTP porte un timeout explicite, cohérent avec le `TimeLimiter` Resilience4j.

### 11.2 Règles de nouvelle tentative

| Qui | Règle |
|---|---|
| A | Peut rejouer **la même** demande (même `transactionId`, même clé). Jamais avec un nouvel identifiant |
| B | **Ne renvoie jamais** une autorisation à C après un timeout. Il envoie un **reversal** |
| B | Peut republier un reversal jusqu'à l'acquittement (même `reversalId`) |
| C | Doit être idempotent sur `transactionId` : B peut envoyer deux fois (panne `DUPLICATE_MESSAGE`) |
| Tous | Un timeout ne produit **jamais** un deuxième débit |

### 11.3 Pannes injectées par l'enseignant (sur le switch)

`SLOW_BANK` (délai ajouté de 0 à 60 000 ms ; au-delà de 5 000 ms, effet identique à une réponse perdue), `BANK_DOWN`, `LOST_RESPONSE` (C décide mais la réponse se perd), `DUPLICATE_MESSAGE` (requête envoyée deux fois). A doit afficher « en attente » et jamais « accepté » ; C doit rester juste sous doublon.

### 11.4 Sécurité et données

- PAN masqué partout sauf chez l'émetteur (chiffré AES-GCM). CVV et OTP hachés chez C.
- Aucun PAN, CVV ou OTP dans les logs, les traces, les clés de cache, les messages d'erreur ni les événements.
- Authentification entre services : en-têtes `X-Client-Id` et `X-Client-Secret` (section 3.4, D8).
- Secrets : variables d'environnement et secrets GitHub, jamais dans le code.

---

## 12. Versionnage et changement de contrat

### 12.1 Versions

Version sémantique `contracts-vX.Y.Z`.

| Changement | Exemple | Version |
|---|---|---|
| Rétro-compatible | Nouveau champ **optionnel**, nouveau code d'erreur | Z ou Y |
| **Rupture** | Champ obligatoire ajouté, champ supprimé ou renommé, sens d'un code modifié, nouvelle valeur d'enum que les clients ne savent pas lire | X |

### 12.2 Procédure

1. Ticket de type « changement de contrat », composants des équipes touchées, avec un exemple **avant / après**.
2. Les équipes touchées approuvent **dans le ticket**.
3. Mise à jour de ce document et des specs, nouveau tag.
4. Commit dans chaque équipe, **sous le même numéro de ticket** (`CFL-n …` ou `T…`).
5. Mise à jour des stubs et des tests de contrat dans le même lot.

Interdit : modifier un contrat par message ou sans ticket ; modifier le dépôt d'une autre équipe.

### 12.3 Tests de contrat

Chaque équipe valide, dans sa CI, ses **réponses** (fournisseur) et ses **requêtes** (consommateur) contre les specs. Un test de contrat qui échoue **bloque le pipeline** avant de casser les autres équipes (CDC §6).

---

## 13. Règles arrêtées

Ces règles sont définitives pour la version 1.0. Les références `(D…)` dans le texte renvoient à ce tableau.

| # | Sujet | Règle |
|---|---|---|
| D1 | Transition `EN_ATTENTE → ANNULEE` | Ajoutée : un reversal réussi après timeout fait passer la transaction de `EN_ATTENTE` à `ANNULEE` |
| D2 | Capture et remboursement partiel | Capture **totale** uniquement. Un remboursement partiel laisse la transaction `CAPTUREE` tant que `refundedAmount < capturedAmount`, puis `REMBOURSEE` |
| D3 | Codes de refus | `BIN_INCONNU` et `TOKEN_INVALIDE` s'ajoutent aux 7 codes du CDC (9 au total) |
| D4 | Idempotence | Comportement exact de la section 3.1 (rejeu, 409 `IDEMPOTENCY_KEY_REUSED`, 409 `REQUEST_IN_PROGRESS`) |
| D5 | Acquittement du reversal | Par l'événement `payment.reversal.ack` (C → B), section 8.5 |
| D6 | Reversal reçu avant l'autorisation | C pose une **pierre tombale** : toute autorisation tardive pour ce `transactionId` est refusée |
| D7 | Attente OTP | L'état vit chez C ; 3 essais maximum ; un code expiré donne `OTP_INVALIDE` ; la durée de vie du code est courte et fixée par C ; **aucun reversal** pendant l'attente |
| D8 | Authentification service à service | En-têtes `X-Client-Id` et `X-Client-Secret` (section 3.4) |
| D9 | Contenu du Token Service | Il stocke une **référence de carte** (`cardRef`), le BIN et les 4 derniers chiffres, **jamais le PAN** (règle CDC : numéro masqué partout sauf chez l'émetteur) |
| D10 | Tokenisation (bonus) | Contrat figé dès maintenant. Appelants : C (provisionner, générer le QR, révoquer) et B (vérifier). Aucune route publique. Implémentation livrée après le chemin obligatoire |
| D11 | Compensation et réconciliation | Format CSV, règles de sélection et API de résultats de la section 9 |
| D12 | CVV en `POS`, pays | CVV facultatif en `POS` ; le pays vient de `merchant.country` |
| D13 | Plages de BIN | B détient la table de routage ; C fournit ses plages de BIN par produit (classique, prépayée, virtuelle) et B les charge |
| D14 | Chemins | `/api/switch/**`, `/api/issuer/**`, `/api/token/**` ; noms Eureka de la section 2 |
| D15 | Plusieurs émetteurs | Le contrat est identique pour tout `issuerId`. L'émetteur de test `BANK_D` est un stub tenu par B, avec le même contrat que C |

---

## 14. Scénarios d'acceptation et validation par l'encadrant

### 14.1 Scénarios d'acceptation (CDC §5)

À faire passer sur l'**environnement commun** avant de clôturer le Sprint 0 et le Sprint 1 :

| # | Scénario | Résultat attendu |
|---|---|---|
| S1 | Paiement accepté (POS) | `AUTORISEE`, un seul débit |
| S2 | Paiement e-commerce avec OTP correct | `EN_ATTENTE` / `OTP_REQUIRED`, puis `AUTORISEE` |
| S3 | Refus pour **chacun** des codes : solde, carte bloquée, carte expirée, plafond, OTP invalide (3 essais), fraude, banque indisponible | `REFUSEE` avec le bon `declineCode`, aucun débit |
| S4 | Timeout chez l'émetteur | `EN_ATTENTE` / `ISSUER_TIMEOUT` ; reversal ; `ANNULEE` ; solde inchangé |
| S5 | **Même demande envoyée deux fois** | Un seul débit ; seconde réponse avec `Idempotent-Replayed: true` |
| S6 | Même clé, corps différent | 409 `IDEMPOTENCY_KEY_REUSED` |
| S7 | Remboursement **total** puis **partiel**, et remboursement au-delà du restant | `REMBOURSEE`/`CAPTUREE` selon D2 ; 409 `REFUND_EXCEEDS_REMAINING` |
| S8 | Reversal reçu **avant** l'autorisation | L'autorisation tardive est refusée (pierre tombale) |
| S9 | Message dupliqué (panne `DUPLICATE_MESSAGE`) | Un seul débit chez C |
| S10 | Réconciliation avec une transaction manquante d'un côté | Écart `MANQUANT_CHEZ_EMETTEUR` ou `MANQUANT_DANS_FICHIER` |
| S11 | Montant décimal (`12.5`) | 400 `INVALID_AMOUNT` |
| S12 | Aucun PAN, CVV ni OTP dans les logs d'un scénario complet | Vérifié par scan de logs |
| S13 | *(bonus)* QR présenté deux fois | Premier : accepté ; second : `REFUSEE` / `TOKEN_INVALIDE` |

### 14.2 Liste de contrôle avant validation

- ☐ Les specs OpenAPI correspondent à ce document et s'ouvrent dans Swagger UI.
- ☐ Chaque spec contient les exemples de la section 5 pour tous les cas.
- ☐ Les événements sont décrits (`events.md` ou AsyncAPI).
- ☐ Les stubs WireMock de chaque équipe existent.
- ☐ Les tests de contrat tournent dans la CI de chaque équipe.

### 14.3 Validation de l'encadrant

| Version | Date | Décision | Remarques |
|---|---|---|---|
| `contracts-v1.0.0` | | ☐ Validé ☐ À corriger | |

---

## 15. Annexe : diagrammes de séquence

### 15.1 Paiement e-commerce avec OTP

```
Client      A (Acquirer)         B (Switch)            C (Issuer)
  │ paie ──▶ │                       │                      │
  │          │ POST /authorizations ▶│                      │
  │          │  (Idempotency-Key=tx) │ route par BIN        │
  │          │                       │ anti-fraude          │
  │          │                       │ POST /authorizations▶│
  │          │                       │◀ 200 EN_ATTENTE/OTP_REQUIRED
  │          │◀ 200 EN_ATTENTE/OTP_REQUIRED                 │
  │◀ saisie du code (SMS simulé reçu chez C)                │
  │ code ──▶ │ POST …/{tx}/otp ─────▶│ POST …/{tx}/otp ────▶│
  │          │                       │◀ 200 AUTORISEE       │
  │          │◀ 200 AUTORISEE        │                      │
```

### 15.2 Timeout et reversal

```
 A                 B                          C
 │ POST authorize ▶│ POST authorize ─────────▶│
 │                 │        … pas de réponse (5 s) …
 │◀ 200 EN_ATTENTE/ISSUER_TIMEOUT              │
 │                 │ publie payment.reversal ──▶ (Kafka)
 │                 │                           │ annule / pose la pierre tombale
 │                 │◀ payment.reversal.ack ────│
 │◀ payment.status (ANNULEE) ── (Kafka)        │
 │ GET statut ────▶│  (filet de sécurité)      │
```

### 15.3 Paiement mobile par QR (bonus)

```
Porteur (app, chez C)     C               Token Service          A (terminal)      B
  │ montant 87,50 ───────▶│ POST payment-payloads ▶│                 │              │
  │◀ QR (token+cryptogramme+atc, 60 s)              │                 │              │
  │ ── présente le QR ───────────────────────────────────────────────▶ scan         │
  │                                                  │                 │ POST authorize (WALLET)
  │                                                  │                 │─────────────▶│
  │                                                  │◀ POST verify ───────────────────│
  │                                                  │ VALID + cardRef │              │
  │                                                  │─────────────────────────────▶ │
  │                                                  │                 │   POST authorize (cardRef) ▶ C
  │                                                  │                 │◀ 200 AUTORISEE
```

### 15.4 Compensation du soir

```
 B                               C
 │ produit compensation-BANK_C-2026-12-16-1.csv
 │ publie clearing.file.ready ──▶│
 │◀ GET …/files/{fileId}/content │
 │                               │ réconcilie, liste les écarts
```
