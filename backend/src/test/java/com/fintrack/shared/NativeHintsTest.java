package com.fintrack.shared;

import org.junit.jupiter.api.Test;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class NativeHintsTest {

    @Test
    void registersArrayTypesHibernateAllocatesReflectively() {
        RuntimeHints hints = new RuntimeHints();
        new NativeHints.Registrar().registerHints(hints, getClass().getClassLoader());
        assertThat(RuntimeHintsPredicates.reflection().onType(UUID[].class)).accepts(hints);
    }
}
