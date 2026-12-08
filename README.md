# TP gRPC — boutique en microservices (Spring Boot 4.2)

Énoncé : [TP-gRPC-Spring-enonce-v1.1.md](TP-gRPC-Spring-enonce-v1.1.md)

| Projet | Rôle | Port |
|---|---|---|
| `shop-proto` | Contrats `.proto` compilés en jar | – |
| `catalog-service` | Produits (unary + server streaming) | 9091 |
| `inventory-service` | Stock (unary + client streaming) | 9092 |
| `order-service` | Commandes (unary + bidi streaming), client des deux autres | 9093 |

## Construire et tester

```bash
mvn install          # à la racine : shop-proto puis les 3 services, tests compris
```

Chaque projet peut aussi se construire seul (`cd catalog-service && mvn verify`), une fois
`shop-proto` installé. Les tests tournent avec un serveur gRPC **en mémoire** (in-process) :
ni port réseau ni autre service démarré. Dans `order-service`, le catalogue et le stock sont
remplacés par des doubles (`FakeCatalog`, `FakeInventory`).

Modifier un contrat : éditer le `.proto` puis `cd shop-proto && mvn install` ; les services
dépendent de `shop-proto` en `1.0.0-SNAPSHOT` (propriété `shop-proto.version`), sans changer leur code.

## Lancer

```bash
java -jar catalog-service/target/catalog-service-1.0.0-SNAPSHOT.jar
java -jar inventory-service/target/inventory-service-1.0.0-SNAPSHOT.jar
java -jar order-service/target/order-service-1.0.0-SNAPSHOT.jar
```

Réglages de `order-service` (surchargeables en ligne de commande) :

```properties
spring.grpc.client.channel.catalog.target=static://localhost:9091
spring.grpc.client.channel.inventory.target=static://localhost:9092
shop.downstream.deadline=2s
```

## Recette

`./recette.sh` déroule les scénarios 1 à 9 avec `grpcurl` (services dans leur état initial).

- **10 — catalogue arrêté** : arrêter `catalog-service` puis commander → `UNAVAILABLE`, `[catalog-service]`.
- **11 — catalogue lent** : relancer le catalogue avec `--catalog.simulated-latency=3s` puis commander
  → `DEADLINE_EXCEEDED` après ~2 s.
  Juste après le redémarrage, le premier appel peut encore répondre `UNAVAILABLE` : le canal gRPC
  attend ~1 s avant de retenter la connexion (backoff). Relancer l'appel.

```bash
grpcurl -plaintext -d '{"customer_id":"CUST-1","lines":[{"sku":"BOOK-001","quantity":1}]}' \
  localhost:9093 shop.order.v1.OrderService/CreateOrder
```

## Choix de conception

- **Montants** : `shop.common.v1.Money { currency, amount_minor }`, en centimes (`int64`). 155,70 € = `15570`.
- **Versionnement** : packages `shop.<domaine>.v1`, un fichier par domaine + `common.proto`.
- **Réservation « tout ou rien »** : `InventoryService/Reserve` prend toutes les lignes d'une commande
  et les contrôle toutes avant d'en décrémenter une seule, sous verrou (`synchronized`). Une commande
  dont une ligne est impossible ne réserve donc rien, sans compensation à gérer, et deux réservations
  simultanées ne peuvent pas rendre le stock négatif.
- **Erreurs en cascade** : `order-service` renvoie le code d'origine, préfixe le message par le service
  en cause (`[catalog-service] …`) et ajoute le trailer `x-error-source` (visible avec `grpcurl -v`).
  Dans le flux `PlaceOrders`, l'erreur est un message `OrderError { code, message, source }`.
- **Délai** : chaque appel sortant porte une deadline de `shop.downstream.deadline` (2 s).
- **Traces** : un `ServerInterceptor` global (`GrpcLoggingInterceptor`) journalise méthode, code et durée
  sans toucher au code métier.
- **Découverte** : la reflection gRPC est active, `grpcurl list` fonctionne sans les `.proto`.
