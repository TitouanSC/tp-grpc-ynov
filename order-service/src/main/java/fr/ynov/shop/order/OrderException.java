package fr.ynov.shop.order;

import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;

/**
 * Echec d'une commande : code gRPC + service a l'origine de l'erreur.
 * Le service en cause est renvoye au client dans la description ("[catalog-service] ...")
 * et dans le trailer "x-error-source".
 */
public class OrderException extends RuntimeException {

    public static final String SELF = "order-service";
    public static final Metadata.Key<String> ERROR_SOURCE =
            Metadata.Key.of("x-error-source", Metadata.ASCII_STRING_MARSHALLER);

    private final Status.Code code;
    private final String source;

    public OrderException(Status.Code code, String message, String source) {
        super(message);
        this.code = code;
        this.source = source;
    }

    public static OrderException invalid(String message) {
        return new OrderException(Status.Code.INVALID_ARGUMENT, message, SELF);
    }

    /** Erreur recue d'un autre service : on garde son code d'origine. */
    public static OrderException fromDownstream(StatusRuntimeException e, String source) {
        Status status = e.getStatus();
        String message = status.getDescription() != null ? status.getDescription() : status.getCode().name();
        return new OrderException(status.getCode(), message, source);
    }

    public Status.Code code() {
        return code;
    }

    public String source() {
        return source;
    }

    public StatusRuntimeException toStatusException() {
        Metadata trailers = new Metadata();
        trailers.put(ERROR_SOURCE, source);
        return Status.fromCode(code)
                .withDescription("[" + source + "] " + getMessage())
                .asRuntimeException(trailers);
    }
}
