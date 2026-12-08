#!/usr/bin/env bash
# Recette (scenarios 1 a 9) : les trois services doivent tourner dans leur etat initial.
# Les scenarios 10 et 11 demandent d'arreter / relancer le catalogue : voir README.md.
set -u
C=localhost:9091; I=localhost:9092; O=localhost:9093
step() { printf '\n\033[1m== %s\033[0m\n' "$*"; }

step "1. Services exposes (reflection, sans .proto)"
for a in $C $I $O; do echo "-- $a"; grpcurl -plaintext $a list; done

step "2. Lister les livres (attendu : 2 produits)"
grpcurl -plaintext -d '{"category":"CATEGORY_BOOK"}' $C shop.catalog.v1.CatalogService/ListProducts

step "3. Reapprovisionner ELEC-002 +5, +3 et NEW-001 +7 (attendu : 3 lignes, 15 unites, ELEC-002=8, NEW-001=7)"
grpcurl -plaintext -d @ $I shop.inventory.v1.InventoryService/Restock <<'JSON'
{"sku":"ELEC-002","quantity":5}
{"sku":"ELEC-002","quantity":3}
{"sku":"NEW-001","quantity":7}
JSON

step "4. Commander 2 x BOOK-001 + 1 x ELEC-001 (attendu : total 15570 centimes, BOOK-001 = 8)"
ORDER=$(grpcurl -plaintext -d '{"customer_id":"CUST-1","lines":[{"sku":"BOOK-001","quantity":2},{"sku":"ELEC-001","quantity":1}]}' \
  $O shop.order.v1.OrderService/CreateOrder)
echo "$ORDER"
ORDER_ID=$(echo "$ORDER" | sed -n 's/.*"order_\{0,1\}[iI]d": "\([^"]*\)".*/\1/p')
grpcurl -plaintext -d '{"sku":"BOOK-001"}' $I shop.inventory.v1.InventoryService/GetStock

step "5. Relire la commande $ORDER_ID (attendu : identique)"
READ=$(grpcurl -plaintext -d "{\"order_id\":\"$ORDER_ID\"}" $O shop.order.v1.OrderService/GetOrder)
echo "$READ"
[ "$READ" = "$ORDER" ] && echo ">> identique a la commande creee" || echo ">> DIFFERENTE !"

step "6. Commander une reference inconnue (attendu : NOT_FOUND, source catalog-service)"
grpcurl -plaintext -v -d '{"customer_id":"CUST-1","lines":[{"sku":"NOPE-001","quantity":1}]}' \
  $O shop.order.v1.OrderService/CreateOrder 2>&1 | grep -E "x-error-source|Code|Message"

step "7. Commander 1 x BOOK-001 + 5 x BOOK-002 (attendu : FAILED_PRECONDITION, BOOK-001 toujours a 8)"
grpcurl -plaintext -d '{"customer_id":"CUST-1","lines":[{"sku":"BOOK-001","quantity":1},{"sku":"BOOK-002","quantity":5}]}' \
  $O shop.order.v1.OrderService/CreateOrder
grpcurl -plaintext -d '{"sku":"BOOK-001"}' $I shop.inventory.v1.InventoryService/GetStock

step "8. Commander sans aucune ligne (attendu : INVALID_ARGUMENT)"
grpcurl -plaintext -d '{"customer_id":"CUST-1"}' $O shop.order.v1.OrderService/CreateOrder

step "9. Lot : valide, invalide, valide (attendu : succes, erreur, succes)"
grpcurl -plaintext -d @ $O shop.order.v1.OrderService/PlaceOrders <<'JSON'
{"customer_id":"CUST-2","lines":[{"sku":"CLOT-001","quantity":1}]}
{"customer_id":"CUST-2","lines":[]}
{"customer_id":"CUST-2","lines":[{"sku":"BOOK-002","quantity":1}]}
JSON
