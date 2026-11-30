# Gestion de commandes — examen systèmes distribués

## État
Étapes 1 à 4 : conception, infrastructure Spring Cloud et gestion des clients. Dix applications Spring Boot autonomes
et une bibliothèque de contrats forment le projet Maven multi-modules.
Customer-Service gère la création, la modification et la consultation des clients.
Inventory et Order seront développés aux étapes suivantes.

## Périmètre retenu
- Clients : création, modification, consultation et liste paginée.
- Catalogue : catégories, produits, prix, ajustement et réservation du stock.
- Commandes : création, lignes, activation, abandon, préparation, expédition, livraison.
- Statistiques : nombre et somme des commandes activées par fenêtre de 5 secondes.
- Interface React (choix de conception), sécurité Keycloak, déploiement Docker Compose.
- Hors périmètre : paiement, facturation, retours, transporteur réel, multi-devise,
  haute disponibilité de production. Pas de suppression physique d'objets référencés.

## Modules Spring Boot
| Module Maven / application Spring Boot | Responsabilité | Port local prévu |
|---|---|---|
| customer-command-service | Agrégat Customer, écritures | 8081 |
| customer-query-service | Projection et lecture clients | 8082 |
| inventory-command-service | Agrégats Category et Product, réservations | 8083 |
| inventory-query-service | Projections catalogue | 8084 |
| order-command-service | Agrégat Order et saga d'activation | 8085 |
| order-query-service | Projections commandes | 8086 |
| analytics-service | Kafka Streams et API de statistiques | 8087 |
| gateway-service | Routage et validation JWT | 8080 |
| discovery-service | Eureka | 8761 |
| config-service | Spring Cloud Config, backend fichiers local | 8888 |

Le parent Maven et une bibliothèque `common-contracts` (commandes, événements,
identifiants) ne sont pas des microservices et ne démarrent pas Spring Boot.
Le frontend, MySQL, Axon Server, Kafka et Keycloak ne sont pas des modules Spring Boot.
Les modules sont initialisés avec un point d’entrée Spring Boot, Actuator et un test HTTP.
Config Server, Eureka et Gateway sont configurés. Les intégrations métier, Axon,
Kafka Streams et la sécurité Keycloak restent à développer.

## Règles métier (décisions du projet lorsque le sujet ne précise pas)
1. Identifiants UUID. Noms non vides ; email syntaxiquement valide ; téléphone texte.
   L'unicité globale d'email n'est pas requise dans ce périmètre.
2. Un produit référence une catégorie existante, non supprimable une fois référencée.
   Prix et stock >= 0, quantité d'une ligne entière > 0. Prix en MAD, BigDecimal,
   deux décimales, arrondi HALF_UP. Remise en pourcentage entre 0 et 100.
3. Total ligne = arrondi(quantité × prixUnitaire × (1 - remise / 100)).
   Total commande = somme des totaux lignes. Aucun calcul monétaire en double.
4. Le prix du catalogue est figé dans la ligne lors de son ajout. Changer ensuite
   le prix catalogue ne modifie pas les anciennes lignes. Une seule ligne par produit.
5. Une commande Créée peut être vide ; son activation exige au moins une ligne,
   un client existant et une adresse de livraison non vide. La date de livraison
   réelle reste vide jusqu'à la livraison. Dates techniques en UTC.
6. Lignes et adresse modifiables uniquement à l'état Créée, hors activation en cours.
   Un indicateur technique activationPending bloque les modifications pendant la saga.
7. Transitions autorisées : Créée → Activée → En préparation → Expédiée → Livrée.
   Abandon possible depuis Créée ou Activée seulement. Abandonnée et Livrée sont terminaux.
   Le passage à Livrée fixe la date réelle de livraison.
8. Stock physique >= stock réservé >= 0. Stock vendable = physique - réservé.
   Disponible/Rupture reflètent ce stock ; Production/Abandon sont des états manuels
   bloquant de nouvelles réservations. Ajuster le stock physique sous le réservé est interdit.
   Une réservation existante peut toujours être libérée ou consommée.
9. Une réservation est identifiée par (orderId, productId), et idempotente.
   Elle réduit le vendable sans réduire le physique ; l'expédition consomme la réservation
   et réduit le physique ; l'abandon libère la réservation.
10. Les réservations sont validées par l'agrégat Product, jamais par une projection
    potentiellement en retard. La concurrence est arbitrée par la version de l'agrégat.

## Activation et cohérence distribuée
L'agrégat Order enregistre ActivationRequested et verrouille les modifications.
Une saga persistante dans order-command-service demande via Axon les réservations
à Inventory. Si toutes réussissent, elle émet la commande d'activation ; Order publie
OrderActivated une seule fois. En cas de refus ou délai dépassé (30 s prévu), la saga
libère les réservations déjà acceptées et laisse la commande Créée après compensation.
Les réponses tardives sont aussi compensées ; une clé de tentative distingue les essais.
Les commandes de libération/consommation sont rejouables sans double effet.
Une demande d'abandon pendant activationPending est refusée jusqu'à résolution.
Préparation/expédition ne sont possibles qu'après activation. La consommation du stock
à l'expédition est réessayée jusqu'à confirmation ; un état technique shipmentPending
empêche la livraison prématurée. Pas de transaction SQL distribuée.
Les références client/catégorie sont validées via Query ; l'absence de suppression physique
évite qu'une référence validée disparaisse. Ce choix ne garantit pas une lecture instantanée.

## Architecture CQRS / Event Sourcing
- Chaque domaine possède deux applications indépendantes : Command et Query.
- Les API d'écriture valident le JWT puis envoient les commandes via Axon Server.
- Les agrégats appliquent les invariants ; Axon Server conserve les événements,
  source de vérité métier. Reconstitution des agrégats par leurs événements.
- Les processeurs d'événements mettent à jour les projections MySQL, avec tokens
  et écritures de projection dans la même transaction. Reprise et replay prévus.
- Les API Query lisent leurs projections : cohérence éventuelle. Une écriture acceptée
  ne garantit pas la visibilité immédiate dans une liste ; l'UI affiche un état en cours.
- Une instance MySQL de développement, schémas et utilisateurs distincts : customer_read,
  inventory_read, order_read, order_process (saga et pont Kafka), customer_process,
  inventory_process, keycloak. Aucun accès SQL d'un domaine aux tables d'un autre.
- Les relations Customer–Order et Product–OrderLine sont des UUID, pas des associations
  JPA ni des jointures entre bases. Order contient ses lignes dans son agrégat.

## Pont Axon → Kafka et statistiques
Le pont est un composant de order-command-service, pas un nouveau microservice.
Un processeur dédié lit OrderActivated depuis Axon. Il écrit dans une outbox MySQL,
avec eventId unique et token de progression dans la même transaction. Un relais publie
sur `orders.activated.v1`, clé orderId, et marque l'entrée après acquittement Kafka.
Un crash après publication peut dupliquer : livraison au moins une fois, pas de promesse
exactly-once de bout en bout. Les projections peuvent être rejouées séparément ; le pont
n'est pas réinitialisé lors de leur replay et conserve son registre d'eventId.
Enveloppe : eventId, eventType, schemaVersion, occurredAt, orderId, totalAmount, currency.
Analytics déduplique par orderId dans un state store persistant, restauré par changelog.
Puis fenêtres fixes non chevauchantes de 5 s, horodatées par occurredAt, grâce de 30 s.
Les événements plus tardifs sont rejetés du calcul et comptés dans une métrique.
Les fenêtres se ferment selon l'avancement du temps du flux, pas une horloge murale.
L'API expose les résultats provisoires puis finaux ; sans événements aucun résultat nouveau
n'est émis. Une annulation ultérieure ne retire pas une activation du total : cet indicateur
mesure l'activité des commandes activées, et non un chiffre d'affaires net.
Une reconstruction complète des statistiques réinitialise ensemble agrégations et déduplication.

## Routage et sécurité
Frontend React → Gateway → services ; /api/customers, /api/products, /api/categories,
/api/orders : GET vers Query, POST/PATCH et actions vers Command.
/api/analytics → analytics-service. Eureka résout les noms des services.
Config Service fournit une configuration non sensible depuis des fichiers montés ; les secrets
viennent de variables d'environnement. Eureka et Config démarrent par adresses fixes.
Keycloak : realm examen, client SPA public, Authorization Code + PKCE S256, sans secret
embarqué. JWT validé à la Gateway ET dans chaque API (signature, issuer, audience, expiration).
Rôles : VIEWER lit catalogue/commandes/stats ; MANAGER lit les clients et gère les écritures ;
ADMIN possède tous ces droits. Il s'agit d'un back-office, pas d'un portail client public.
Les événements ne transportent aucun access token. Axon/Kafka/MySQL/Eureka/Config restent
sur le réseau Docker interne ; ports administratifs locaux uniquement si nécessaires.
L'authentification interne Axon/Kafka et TLS seront configurées selon le profil de déploiement ;
le réseau local isolé n'est pas présenté comme une sécurité de production.

## Vérifications prévues aux étapes d'implémentation
- Refus d'une quantité négative, d'une remise > 100 et d'une transition illégale.
- Deux activations concurrentes ne peuvent pas réserver le même stock disponible.
- Échec d'une ligne : compensation des réservations partielles et reprise de saga.
- Redémarrage/replay : projection restaurée sans doubler l'activation dans les statistiques.
- Événement Kafka dupliqué : aucun double comptage ; fenêtres et retard vérifiés.
- Accès sans token : 401 ; rôle insuffisant : 403 ; lecture après projection testée.
- Parcours complet : client → produit → commande → activation → livraison et statistiques.

## Documentation locale
`rapport/main.tex` et `rapport/images/` constituent le rapport ; `diagrams/` contient les
sources PlantUML et le générateur des images. Ces dossiers et .gitignore sont exclus de Git
à la demande du propriétaire. Deux figures pour l'étape 1, aucune capture supplémentaire.
Aucun commit ou push automatique. Étape suivante : développement de Inventory-Service.

## Références techniques consultées
- Axon : https://docs.axoniq.io/axon-framework-reference/4.11/events/event-processors/streaming/
- Kafka Streams : https://kafka.apache.org/26/documentation/streams/developer-guide/dsl-api/
- Keycloak : https://www.keycloak.org/securing-apps/oidc-layers
Versions du socle indiquées ci-dessous ; les intégrations seront vérifiées à leur implémentation.

## Reproduire les documents locaux
- Diagramme de classes : `java -jar /chemin/plantuml.jar -tpng -o ../rapport/images diagrams/classes.puml`.
- Architecture de présentation : `python3 diagrams/render_architecture.py` (Pillow).
  `diagrams/architecture.puml` fournit aussi une version PlantUML du graphe technique.
- Rapport : modifier uniquement `rapport/main.tex`. Ne pas générer de PDF automatiquement.
- Les images sont déjà insérées ; aucune capture à fournir pour cette étape.

## Étape 2 — Socle Maven et infrastructure

Versions fixées : Java 17, Maven 3.9+, Spring Boot 3.5.16, Spring Cloud BOM 2025.0.3,
Axon BOM 4.12.3 ; MySQL 8.4.7, Axon Server 2025.2.0, Kafka 3.9.1 (KRaft, sans ZooKeeper).
La [matrice Spring Cloud](https://spring.io/projects/spring-cloud/) associe 2025.0.x à Boot 3.5.x.
Les BOM préparent la gestion des dépendances ; leur présence ne signifie pas que les
connecteurs Axon, les routes Gateway ou le serveur Eureka sont déjà implémentés.

### Construire et vérifier
```bash
python3 scripts/init-env.py
mvn verify
docker compose config --quiet
docker compose up -d --wait mysql axonserver kafka
docker compose run --rm kafka-init
./scripts/check-infra.sh
```
Java 17, Maven, Docker Engine avec Compose, Python 3 et curl sont nécessaires.
Le script de secrets conserve un `.env` existant ; `.env.example` contient uniquement des exemples.
Si la résolution Maven est déjà en cache, `mvn -o verify` fonctionne hors connexion.
Les tests ouvrent un port HTTP aléatoire pour chaque application et vérifient `/actuator/health`.
`common-contracts` produit un JAR bibliothèque ; les dix autres modules produisent des JAR exécutables.

### Démarrer un module applicatif
```bash
java -jar customer-command-service/target/customer-command-service-0.0.1-SNAPSHOT.jar
```
Démarrer d’abord Config Server et Eureka selon la section Étape 3 ci-dessous.
L’endpoint local est `http://localhost:8081/actuator/health`. Les autres ports figurent
au tableau des modules. Customer utilise désormais Axon Server et MySQL (voir étape 4). Les autres domaines restent des squelettes.
Les API de santé écoutent sur 127.0.0.1 ; un futur conteneur applicatif devra recevoir
`SERVER_ADDRESS=0.0.0.0` et une adresse `SERVICE_IP` accessible à ses pairs.

### Infrastructure locale
- MySQL : `localhost:3306`, sept schémas avec comptes séparés et droits limités au schéma.
- Axon Server : interface `http://localhost:8024`, connexion gRPC sur 8124.
- Kafka : `localhost:9092` depuis l'hôte, `kafka:29092` depuis le réseau Compose.
- Topic `orders.activated.v1` : trois partitions, une réplique (développement mono-broker).
- Volumes persistants pour MySQL, Kafka, données et événements Axon. Ports publiés sur loopback.
- `docker compose stop` arrête les services sans effacer les données.

Le script MySQL est exécutable et encapsule ses options Bash dans un sous-shell : il ne
perturbe pas l'entrypoint de l'image. Il s'exécute automatiquement uniquement lors de
l'initialisation d'un volume vide. Modifier `.env` ne change pas les mots de passe déjà
enregistrés dans une base existante. Les mots de passe de comptes applicatifs acceptent
lettres, chiffres, tirets et underscores ; le générateur produit de l'hexadécimal compatible.
Le contrôle vérifie les schémas, l'authentification de chaque compte, le refus d'accès à
un autre schéma, la santé Axon et les paramètres du topic Kafka.

### Captures pour le rapport (deux au maximum)
1. `mvn verify` : résumé final montrant tous les modules en SUCCESS et BUILD SUCCESS.
2. `docker compose ps -a` puis `./scripts/check-infra.sh` : services healthy,
   comptes SQL isolés, Axon UP et topic Kafka présent. Ne pas capturer le contenu de `.env`.
Les figures du rapport référencent les captures numérotées `images/image1.png`, `images/image2.png`, etc.

### Résultat de validation de l'étape 2
`mvn -o verify` : **BUILD SUCCESS**, dix tests HTTP réussis, zéro échec.
MySQL, Axon Server et Kafka : **healthy**. Le contrôle d'infrastructure est passé
(sept schémas, comptes isolés, Axon UP, topic à trois partitions).
Le générateur de secrets a été vérifié dans un répertoire temporaire : permissions 0600
et conservation d'un fichier existant. La régression Bash de l'initialisation MySQL est corrigée.
Le rapport LaTeX a été mis à jour et contrôlé statiquement, sans compilation PDF.

## Étape 3 — Config Server, Eureka et Gateway

### Fonctionnement
- **Config Server (8888)** : profil `native`, fichiers YAML dans `config-repo/`.
  `application.yml` fournit les réglages communs et chaque fichier de service ses réglages propres.
  Les routes de la Gateway sont définies dans `gateway-service.yml`.
- **Eureka (8761)** : registre autonome, sans enregistrement de lui-même ni dépendance à Config Server.
- **Gateway (8080)** : Spring Cloud Gateway WebFlux et LoadBalancer ; les URI `lb://...`
  utilisent les instances découvertes dans Eureka. Le routage automatique par nom est désactivé.
- **Huit clients** : les six modules métier, Analytics et Gateway importent leur configuration
  et s'enregistrent dans Eureka. Config Server et Eureka gardent une configuration de démarrage locale.
- L'import Config est **obligatoire** hors profil `test` : une panne de Config Server empêche
  le démarrage d'un client, plutôt que de démarrer avec des routes manquantes.
- Les modifications de configuration sont prises en compte au redémarrage du client.
  Aucun endpoint de refresh ni exposition d'Actuator `env` n'est activé.

| Chemin conservé vers le service | GET / HEAD | POST / PUT / PATCH / DELETE |
|---|---|---|
| `/api/customers` et sous-chemins | customer-query-service | customer-command-service |
| `/api/products` et sous-chemins | inventory-query-service | inventory-command-service |
| `/api/categories` et sous-chemins | inventory-query-service | inventory-command-service |
| `/api/orders` et sous-chemins | order-query-service | order-command-service |
| `/api/analytics` et sous-chemins | analytics-service | aucune route |

Une route autorise le transport d'une méthode ; les futurs contrôleurs et règles métier
valideront l'opération. Le chemin, les paramètres et le corps sont transmis sans réécriture.
Un backend absent produit 503 ; un chemin sans route produit 404. Les contrôleurs métier
n'existent pas encore : un backend présent peut lui-même retourner 404.
OAuth2/Keycloak reste l'étape 8 ; les services sont pour l'instant réservés à la machine locale.

### Démarrage local (depuis la racine du dépôt)
Construire avec `mvn verify`, puis ouvrir un terminal par application :
```bash
java -jar config-service/target/config-service-0.0.1-SNAPSHOT.jar
java -jar discovery-service/target/discovery-service-0.0.1-SNAPSHOT.jar
# Après disponibilité de Config et Eureka :
java -jar customer-query-service/target/customer-query-service-0.0.1-SNAPSHOT.jar
java -jar gateway-service/target/gateway-service-0.0.1-SNAPSHOT.jar
```
Ces commandes sont indépendantes et restent au premier plan. Arrêt avec Ctrl+C.
L'interface Eureka est disponible sur `http://localhost:8761` ; l'enregistrement et
la découverte peuvent prendre quelques secondes.
```bash
curl --fail http://localhost:8888/customer-query-service/default
curl --fail http://localhost:8080/actuator/health
```
Pour démarrer depuis un autre répertoire, définir `CONFIG_REPO_LOCATION=file:/chemin/absolu/config-repo/`.
Variables des clients : `CONFIG_SERVER_URL` (défaut `http://localhost:8888`),
`EUREKA_URL` (défaut `http://localhost:8761/eureka/`), `SERVICE_IP` (défaut `127.0.0.1`),
`SERVER_PORT` et `SERVER_ADDRESS`. Ne jamais placer de secrets dans `config-repo/`.
Le déploiement Docker complet des applications reste prévu à l'étape 10.

### Validation reproductible
```bash
mvn verify
python3 scripts/check-platform.py
```
Les tests des clients utilisent le profil `test` sans accès distant. Les tests Gateway
chargent le vrai fichier des routes avec des backends HTTP de test et une découverte locale.
Ils couvrent les domaines, les méthodes, le corps, les paramètres et les chemins interdits.
Les tests Config vérifient le contenu réellement servi ; ceux d'Eureka vérifient son registre.

Le contrôle d'intégration lance quatre JAR sur des ports temporaires : Config, Eureka,
Inventory Command et Gateway. Il vérifie l'import distant d'un vrai client et son enregistrement.
Un backend HTTP de contrôle est enregistré comme Inventory Query dans ce registre isolé,
puis appelé via la Gateway et Eureka. Il ne simule aucune fonctionnalité métier.
Le contrôle vérifie aussi 503 sans backend et 404 pour `/eureka/apps` via la Gateway.
Tous les processus créés sont arrêtés à la fin ; les journaux restent dans `target/step3-*`.
Docker n'est pas nécessaire pour ce contrôle.

Références : [Config Client](https://docs.spring.io/spring-cloud-config/reference/client.html),
[backend natif](https://docs.spring.io/spring-cloud-config/reference/server/environment-repository/file-system-backend.html),
[Eureka](https://docs.spring.io/spring-cloud-netflix/reference/spring-cloud-netflix.html),
[Gateway WebFlux](https://docs.spring.io/spring-cloud-gateway/reference/4.3/index.html).

### Résultat de l'étape 3
`mvn verify` : **BUILD SUCCESS**, 27 tests réussis, zéro échec.
Le contrôle d'intégration est passé : configuration distante chargée par Customer Query,
enregistrement Eureka, routage réel Gateway → Eureka → backend de contrôle, 503 sans
instance disponible et 404 pour un chemin technique non routé. Les processus temporaires
ont été arrêtés. Rapport LaTeX mis à jour avec deux emplacements de captures, sans PDF.

## Étape 4 — Customer-Service (CQRS et Event Sourcing)

- `POST /api/customers` : crée un client, retourne 201 et son UUID.
- `PUT /api/customers/{id}` : remplace ses coordonnées, retourne 200 ; 404 si absent.
- `GET /api/customers/{id}` : consulte la projection ; 404 tant que le client n'est pas projeté.
- `GET /api/customers?page=0&size=20` : liste paginée, taille entre 1 et 100, tri stable par UUID.
- Corps POST/PUT : `name`, `address`, `email`, `phone`, tous obligatoires.
  Limites : 255, 1000, 254 et 40 caractères ; email avec domaine contenant un point.
- Command : agrégat Axon, événements `CustomerCreated` / `CustomerUpdated`, historique dans Axon Server.
- Query : projection JPA dans `customer_read`, processeur tracking, token persistant et mises à jour
  transactionnelles. Le numéro de séquence rend les événements déjà appliqués inoffensifs.
- Les coordonnées sont un contrat partagé sans dépendance Spring. Aucune jointure interservice.
- Après 201/200, la lecture peut être momentanément ancienne : attendre la projection avant de consulter.
  Ni suppression physique, ni unicité globale de l'email, ni sécurité OAuth2 à cette étape.

### Exécution locale
```bash
mvn -pl customer-command-service,customer-query-service -am verify
# Le premier démarrage des services techniques suppose aussi leur construction à l'étape 3.
docker compose up -d --wait mysql axonserver
# Dans chaque terminal des modules Customer, charger les secrets locaux :
set -a
source .env
set +a
# Config Server et Eureka doivent déjà fonctionner.
java -jar customer-command-service/target/customer-command-service-0.0.1-SNAPSHOT.jar
# Dans un autre terminal avec les mêmes variables :
java -jar customer-query-service/target/customer-query-service-0.0.1-SNAPSHOT.jar
# Gateway reste sur 8080.
```
`AXON_SERVER` vaut `localhost:8124` par défaut. `CUSTOMER_DB_URL` peut remplacer l'URL MySQL.
Le mot de passe `CUSTOMER_READ_PASSWORD` vient de `.env`. Hibernate crée/actualise le schéma
pour ce projet local ; une migration versionnée sera préférable pour un déploiement durable.
Axon conserve le nom de nœud `axonserver` et annonce `localhost` pour les JVM exécutées sur l'hôte.
Sa mémoire Java est limitée à 512 Mo dans ce profil de développement. Le futur déploiement entièrement
conteneurisé devra annoncer un nom accessible aux conteneurs, via `AXON_PUBLIC_HOST`.

```bash
curl -i -X POST http://localhost:8080/api/customers \
  -H 'Content-Type: application/json' \
  -d '{"name":"Charaf Barou","address":"Mohammedia","email":"charaf@example.com","phone":"0600000000"}'
# Réutiliser l'UUID de la réponse :
curl http://localhost:8080/api/customers/UUID
curl 'http://localhost:8080/api/customers?page=0&size=10'
```
Les agrégats sont reconstruits automatiquement depuis Axon lors d'une nouvelle commande.
Le gestionnaire de reset de projection permet une reconstruction par replay lorsque le
processeur est arrêté puis ses tokens réinitialisés ; aucune API publique de reset n'est exposée.

### Contrôle réel
```bash
python3 scripts/check-customer.py
```
Ce script utilise MySQL/Axon existants et démarre cinq applications sur des ports temporaires.
Il contrôle la création/modification via Gateway, la projection, les erreurs 400/404,
puis redémarre Command et modifie à nouveau le même client pour vérifier l'Event Sourcing.
Il conserve un client de validation, affiche son UUID et arrête les JVM qu'il a créées.
Les tests Maven utilisent un event store en mémoire côté Command et H2 côté Query ; ils
vérifient aussi l'idempotence de la projection et sa reconstruction après reset.
Le contrôle de plateforme de l'étape 3 utilise désormais Inventory Command comme client
léger afin de rester indépendant de MySQL/Axon.

### Figures du rapport
Les fichiers vont dans `rapport/images/`. Après `classes.png`, la numérotation est continue :
- `image1.png` : résumé Maven de l'initialisation.
- `image2.png` : état et contrôle de l'infrastructure Docker.
- `image3.png` : registre Eureka et applications enregistrées.
- `image4.png` : validation de Config Server et du routage Gateway.
- `image5.png` : création d'un client (201) et consultation GET du même UUID via Gateway.
- `image6.png` : modification PUT du client et événements CustomerCreated/CustomerUpdated dans Axon.
Le rapport contient uniquement les explications du projet et les légendes, sans consignes de capture.
