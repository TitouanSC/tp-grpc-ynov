package fr.ynov.shop.order;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Reglages des appels sortants.
 * Les adresses, elles, se reglent via spring.grpc.client.channel.{catalog,inventory}.target.
 *
 * @param deadline delai maximal d'un appel vers un autre service (2 s par defaut)
 */
@ConfigurationProperties("shop.downstream")
public record DownstreamProperties(Duration deadline) {

    public DownstreamProperties {
        if (deadline == null) {
            deadline = Duration.ofSeconds(2);
        }
    }
}
