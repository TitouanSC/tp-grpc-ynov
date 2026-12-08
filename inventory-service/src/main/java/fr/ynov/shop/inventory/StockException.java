package fr.ynov.shop.inventory;

import io.grpc.Status;

/** Erreur metier du stock, portant le code gRPC a renvoyer. */
public class StockException extends RuntimeException {

    private final Status.Code code;

    public StockException(Status.Code code, String message) {
        super(message);
        this.code = code;
    }

    public Status toStatus() {
        return Status.fromCode(code).withDescription(getMessage());
    }
}
