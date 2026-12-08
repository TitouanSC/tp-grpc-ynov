package fr.ynov.shop.inventory;

import fr.ynov.shop.common.v1.SkuQuantity;
import fr.ynov.shop.inventory.v1.Reservation;
import fr.ynov.shop.inventory.v1.RestockSummary;
import fr.ynov.shop.inventory.v1.StockLevel;
import io.grpc.Status;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Stock en memoire. Toutes les operations qui lisent puis modifient le stock sont
 * synchronisees : deux reservations simultanees ne peuvent pas passer toutes les deux
 * le controle "stock suffisant", donc le stock ne devient jamais negatif.
 */
@Component
public class StockStore {

    private final Map<String, Integer> stock = new HashMap<>();

    public StockStore() {
        reset();
    }

    /** Remet le stock dans son etat initial (donnees du TP). */
    public synchronized void reset() {
        stock.clear();
        stock.put("BOOK-001", 10);
        stock.put("BOOK-002", 3);
        stock.put("ELEC-001", 5);
        stock.put("ELEC-002", 0);
        stock.put("CLOT-001", 20);
    }

    public synchronized int quantity(String sku) {
        return stock.getOrDefault(sku, 0);
    }

    /** Reserve toutes les lignes ou aucune. */
    public synchronized List<Reservation> reserve(List<SkuQuantity> items) {
        if (items.isEmpty()) {
            throw new StockException(Status.Code.INVALID_ARGUMENT, "La réservation ne contient aucune ligne");
        }
        // 1. Validation et cumul par reference (une reference peut apparaitre sur plusieurs lignes)
        Map<String, Integer> requested = new LinkedHashMap<>();
        for (SkuQuantity item : items) {
            validate(item);
            requested.merge(item.getSku(), item.getQuantity(), Integer::sum);
        }
        // 2. Controle de toutes les lignes avant toute modification
        for (Map.Entry<String, Integer> entry : requested.entrySet()) {
            int available = quantity(entry.getKey());
            if (available < entry.getValue()) {
                throw new StockException(Status.Code.FAILED_PRECONDITION,
                        "Stock insuffisant pour " + entry.getKey() + " : demandé " + entry.getValue()
                                + ", disponible " + available);
            }
        }
        // 3. Application
        List<Reservation> reservations = new ArrayList<>();
        for (SkuQuantity item : items) {
            int remaining = stock.merge(item.getSku(), -item.getQuantity(), Integer::sum);
            reservations.add(Reservation.newBuilder()
                    .setReservationId("RES-" + UUID.randomUUID())
                    .setSku(item.getSku())
                    .setQuantity(item.getQuantity())
                    .setRemainingQuantity(remaining)
                    .build());
        }
        return reservations;
    }

    /** Applique un lot de reapprovisionnement d'un seul coup et renvoie le bilan. */
    public synchronized RestockSummary restock(List<SkuQuantity> lines) {
        lines.forEach(this::validate);
        Set<String> touched = new LinkedHashSet<>();
        int totalUnits = 0;
        for (SkuQuantity line : lines) {
            stock.merge(line.getSku(), line.getQuantity(), Integer::sum);
            touched.add(line.getSku());
            totalUnits += line.getQuantity();
        }
        RestockSummary.Builder summary = RestockSummary.newBuilder()
                .setLineCount(lines.size())
                .setTotalUnits(totalUnits);
        touched.forEach(sku -> summary.addFinalLevels(
                StockLevel.newBuilder().setSku(sku).setQuantity(stock.get(sku))));
        return summary.build();
    }

    private void validate(SkuQuantity item) {
        if (item.getSku().isBlank()) {
            throw new StockException(Status.Code.INVALID_ARGUMENT, "La référence (sku) est obligatoire");
        }
        if (item.getQuantity() <= 0) {
            throw new StockException(Status.Code.INVALID_ARGUMENT,
                    "Quantité invalide pour " + item.getSku() + " : " + item.getQuantity());
        }
    }
}
