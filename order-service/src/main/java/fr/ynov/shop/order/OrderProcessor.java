package fr.ynov.shop.order;

import com.google.protobuf.Timestamp;
import fr.ynov.shop.catalog.v1.CatalogServiceGrpc;
import fr.ynov.shop.catalog.v1.GetProductRequest;
import fr.ynov.shop.catalog.v1.Product;
import fr.ynov.shop.common.v1.Money;
import fr.ynov.shop.common.v1.SkuQuantity;
import fr.ynov.shop.inventory.v1.InventoryServiceGrpc;
import fr.ynov.shop.inventory.v1.Reservation;
import fr.ynov.shop.inventory.v1.ReserveRequest;
import fr.ynov.shop.order.v1.CreateOrderRequest;
import fr.ynov.shop.order.v1.Order;
import fr.ynov.shop.order.v1.OrderLine;
import fr.ynov.shop.order.v1.OrderStatus;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

/** Logique de creation de commande, partagee par l'appel unaire et le flux bidirectionnel. */
@Component
public class OrderProcessor {

    private static final String CATALOG = "catalog-service";
    private static final String INVENTORY = "inventory-service";

    private final CatalogServiceGrpc.CatalogServiceBlockingStub catalog;
    private final InventoryServiceGrpc.InventoryServiceBlockingStub inventory;
    private final DownstreamProperties downstream;
    private final Map<String, Order> orders = new ConcurrentHashMap<>();

    public OrderProcessor(CatalogServiceGrpc.CatalogServiceBlockingStub catalog,
                          InventoryServiceGrpc.InventoryServiceBlockingStub inventory,
                          DownstreamProperties downstream) {
        this.catalog = catalog;
        this.inventory = inventory;
        this.downstream = downstream;
    }

    public Order create(CreateOrderRequest request) {
        validate(request);

        // 1. Verification de tous les produits aupres du catalogue (rien n'est encore reserve)
        Map<String, Product> products = new LinkedHashMap<>();
        for (SkuQuantity line : request.getLinesList()) {
            products.computeIfAbsent(line.getSku(), this::fetchProduct);
        }

        // 2. Reservation de toutes les lignes en un seul appel "tout ou rien" :
        //    si une ligne ne peut pas etre servie, aucune n'est reservee.
        List<Reservation> reservations = reserve(request.getLinesList());

        // 3. Calcul des montants (en centimes, jamais en flottant)
        String currency = products.values().iterator().next().getPrice().getCurrency();
        Order.Builder order = Order.newBuilder()
                .setOrderId("ORD-" + UUID.randomUUID())
                .setCustomerId(request.getCustomerId())
                .setStatus(OrderStatus.ORDER_STATUS_CONFIRMED)
                .setCreatedAt(now());
        long total = 0;
        for (int i = 0; i < request.getLinesCount(); i++) {
            SkuQuantity line = request.getLines(i);
            Product product = products.get(line.getSku());
            long lineTotal = Math.multiplyExact(product.getPrice().getAmountMinor(), (long) line.getQuantity());
            total = Math.addExact(total, lineTotal);
            order.addLines(OrderLine.newBuilder()
                    .setSku(line.getSku())
                    .setProductName(product.getName())
                    .setQuantity(line.getQuantity())
                    .setUnitPrice(product.getPrice())
                    .setLineTotal(money(currency, lineTotal))
                    .setReservationId(reservations.get(i).getReservationId()));
        }
        order.setTotal(money(currency, total));

        Order created = order.build();
        orders.put(created.getOrderId(), created);
        return created;
    }

    public Optional<Order> find(String orderId) {
        return Optional.ofNullable(orders.get(orderId));
    }

    private void validate(CreateOrderRequest request) {
        if (request.getCustomerId().isBlank()) {
            throw OrderException.invalid("Le client (customer_id) est obligatoire");
        }
        if (request.getLinesCount() == 0) {
            throw OrderException.invalid("La commande ne contient aucune ligne");
        }
        for (SkuQuantity line : request.getLinesList()) {
            if (line.getSku().isBlank()) {
                throw OrderException.invalid("Une ligne n'a pas de référence (sku)");
            }
            if (line.getQuantity() <= 0) {
                throw OrderException.invalid("Quantité invalide pour " + line.getSku() + " : " + line.getQuantity());
            }
        }
    }

    private Product fetchProduct(String sku) {
        try {
            return catalog
                    .withDeadlineAfter(downstream.deadline().toMillis(), TimeUnit.MILLISECONDS)
                    .getProduct(GetProductRequest.newBuilder().setSku(sku).build());
        } catch (StatusRuntimeException e) {
            throw OrderException.fromDownstream(e, CATALOG);
        }
    }

    private List<Reservation> reserve(List<SkuQuantity> lines) {
        try {
            return inventory
                    .withDeadlineAfter(downstream.deadline().toMillis(), TimeUnit.MILLISECONDS)
                    .reserve(ReserveRequest.newBuilder().addAllItems(lines).build())
                    .getReservationsList();
        } catch (StatusRuntimeException e) {
            throw OrderException.fromDownstream(e, INVENTORY);
        }
    }

    private static Money money(String currency, long amountMinor) {
        return Money.newBuilder().setCurrency(currency).setAmountMinor(amountMinor).build();
    }

    private static Timestamp now() {
        Instant now = Instant.now();
        return Timestamp.newBuilder().setSeconds(now.getEpochSecond()).setNanos(now.getNano()).build();
    }

    /** Utilise en cas d'erreur inattendue (bug) : on ne divulgue pas le detail technique. */
    static OrderException internal(RuntimeException e) {
        return new OrderException(Status.Code.INTERNAL, "Erreur interne : " + e.getClass().getSimpleName(),
                OrderException.SELF);
    }
}
