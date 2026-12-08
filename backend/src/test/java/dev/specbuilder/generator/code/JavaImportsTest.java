package dev.specbuilder.generator.code;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class JavaImportsTest {

    private static final Map<String, Set<String>> GENERATED = Map.of("com.example.dto", Set.of("Order", "Payment"));

    @Test
    void keepsUsedImportsAndRemovesTheRest() {
        String source = """
                package com.example.web;

                import com.example.dto.*;
                import jakarta.validation.Valid;
                import java.math.BigDecimal;
                import java.util.UUID;
                import org.springframework.web.bind.annotation.GetMapping;
                import org.springframework.web.bind.annotation.PostMapping;
                import org.springframework.web.bind.annotation.RequestBody;

                /** Orders. */
                public class OrdersController {

                    @PostMapping("/orders")
                    public Order create(@Valid @RequestBody Order order) {
                        return order;
                    }
                }
                """;
        assertThat(JavaImports.prune(source, GENERATED)).isEqualTo("""
                package com.example.web;

                import com.example.dto.*;
                import jakarta.validation.Valid;
                import org.springframework.web.bind.annotation.PostMapping;
                import org.springframework.web.bind.annotation.RequestBody;

                /** Orders. */
                public class OrdersController {

                    @PostMapping("/orders")
                    public Order create(@Valid @RequestBody Order order) {
                        return order;
                    }
                }
                """);
    }

    @Test
    void namesInCommentsAndStringsDoNotCountButJavadocLinksDo() {
        String source = """
                package com.example.web;

                import java.math.BigDecimal;
                import java.time.LocalDate;
                import java.util.UUID;
                import com.example.error.NotFoundException;

                /** Uses {@link LocalDate} values. @throws NotFoundException when missing */
                class Dates {
                    // a BigDecimal would do too
                    String text = "UUID";
                }
                """;
        String pruned = JavaImports.prune(source, GENERATED);
        assertThat(pruned).contains("import java.time.LocalDate;", "import com.example.error.NotFoundException;")
                .doesNotContain("BigDecimal;", "import java.util.UUID;");
    }

    @Test
    void wildcardOfAGeneratedPackageGoesWhenNoneOfItsClassesIsUsed() {
        String source = """
                package com.example.web;

                import com.example.dto.*;
                import org.other.*;

                class Health {
                    String status() { return "UP"; }
                }
                """;
        String pruned = JavaImports.prune(source, GENERATED);
        assertThat(pruned).doesNotContain("com.example.dto").contains("import org.other.*;");
    }

    @Test
    void staticImportsAreCheckedByMemberName() {
        String source = """
                package com.example;

                import static org.assertj.core.api.Assertions.assertThat;
                import static org.mockito.Mockito.mock;

                class ATest {
                    void t() { assertThat(1).isEqualTo(1); }
                }
                """;
        assertThat(JavaImports.prune(source, GENERATED)).contains("assertThat;").doesNotContain("mock;");
    }

    @Test
    void untouchedWhenEverythingIsUsed() {
        String source = "package a;\n\nimport java.util.List;\n\nclass A { List<String> l; }\n";
        assertThat(JavaImports.prune(source, GENERATED)).isSameAs(source);
    }
}
