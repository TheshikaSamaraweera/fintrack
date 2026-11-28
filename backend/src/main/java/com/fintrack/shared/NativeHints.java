package com.fintrack.shared;

import org.springframework.aot.hint.MemberCategory;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ImportRuntimeHints;

import java.util.UUID;

/**
 * GraalVM native-image hints that Spring/Hibernate can't infer.
 * Hibernate's multi-id loader allocates arrays of the ID type reflectively (e.g. {@code UUID[]}).
 * Add entries here when the native smoke test reports "instantiated reflectively but was never registered".
 */
@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(NativeHints.Registrar.class)
class NativeHints {

    static class Registrar implements RuntimeHintsRegistrar {
        @Override
        public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
            hints.reflection()
                    .registerType(UUID[].class, MemberCategory.UNSAFE_ALLOCATED)
                    .registerType(Long[].class, MemberCategory.UNSAFE_ALLOCATED)
                    .registerType(String[].class, MemberCategory.UNSAFE_ALLOCATED)
                    .registerType(Money.class, MemberCategory.INVOKE_PUBLIC_METHODS,
                            MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS, MemberCategory.DECLARED_FIELDS);
        }
    }
}
