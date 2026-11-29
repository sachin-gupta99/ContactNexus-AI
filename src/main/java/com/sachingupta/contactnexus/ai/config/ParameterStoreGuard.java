package com.sachingupta.contactnexus.ai.config;

import io.awspring.cloud.parameterstore.ParameterStorePropertySource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Fails startup when a required secret did not come from Parameter Store.
 *
 * <p>Spring Cloud AWS only fails on errors (access denied, bad region). An empty
 * or misspelled path loads nothing and the app starts anyway, with no Groq key and
 * RabbitMQ pointing at localhost. This turns that into a clear startup error that
 * names the missing parameters. Only property names are logged, never values.
 *
 * <p>Off when {@code spring.cloud.aws.parameterstore.enabled=false} (local runs and tests).
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "spring.cloud.aws.parameterstore.enabled", matchIfMissing = true)
public class ParameterStoreGuard {

    /** Spring property -> the SSM parameter it must come from (see spring.config.import). */
    static final Map<String, String> REQUIRED = new LinkedHashMap<>();

    static {
        REQUIRED.put("spring.ai.openai.api-key", "/ContactNexus/ai/groq/api-key");
        REQUIRED.put("spring.rabbitmq.addresses", "/ContactNexus/ai/rabbitmq/addresses");
    }

    public ParameterStoreGuard(ConfigurableEnvironment env) {
        Set<String> loaded = loadedFromParameterStore(env);
        List<String> missing = missing(loaded);
        if (!missing.isEmpty()) {
            // Names only: tells you whether the path/region was right but a parameter is misnamed.
            log.error("Parameter Store loaded {} properties: {}", loaded.size(), loaded);
            throw new IllegalStateException(
                    "Required SSM parameters not found: " + missing
                            + ". Create them (SecureString) in region "
                            + env.getProperty("spring.cloud.aws.parameterstore.region", "<unset>")
                            + ", or set spring.cloud.aws.parameterstore.enabled=false for a local run.");
        }
        log.info("Loaded {} properties from Parameter Store: {}", loaded.size(), loaded);
    }

    /** Property names (never values) that came from a Parameter Store import. */
    static Set<String> loadedFromParameterStore(ConfigurableEnvironment env) {
        return env.getPropertySources().stream()
                .filter(ParameterStorePropertySource.class::isInstance)
                .flatMap(ps -> Arrays.stream(((EnumerablePropertySource<?>) ps).getPropertyNames()))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    static List<String> missing(Set<String> loaded) {
        return REQUIRED.entrySet().stream()
                .filter(e -> !loaded.contains(e.getKey()))
                .map(Map.Entry::getValue)
                .toList();
    }
}
