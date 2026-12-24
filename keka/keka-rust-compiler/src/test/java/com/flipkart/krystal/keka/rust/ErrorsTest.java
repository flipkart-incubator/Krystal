package com.flipkart.krystal.keka.rust;

import static org.assertj.core.api.Assertions.assertThat;

import com.flipkart.krystal.keka.rust.diag.Diagnostics;
import com.flipkart.krystal.keka.rust.parse.AstBuilder;
import com.flipkart.krystal.keka.rust.resolve.MethodDesugarer;
import com.flipkart.krystal.keka.rust.resolve.Resolver;
import com.flipkart.krystal.keka.rust.resolve.SymbolTable;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Error models and failing with one ({@code err}): what the compiler accepts, and what it rejects.
 */
class ErrorsTest {

  private static final String MODELS =
      """
      package test;
      `val model Card(number: string)
      err NotFound(id: string)
      `union err LookupError { NotFound; Forbidden(key: string); TooLate(); }
      """;

  private static String diagnose(String source) {
    Diagnostics diagnostics = new Diagnostics();
    var parsed = new AstBuilder(diagnostics).buildSource(Path.of("errors.keka"), source);
    var vajrams = MethodDesugarer.desugar(parsed.vajrams(), parsed.models(), diagnostics);
    var table = SymbolTable.build(vajrams, parsed.annotationDefs(), parsed.models(), diagnostics);
    Resolver.validate(vajrams, table, diagnostics);
    return diagnostics.all().toString();
  }

  /** An errable vajram that fails with {@code thrown} when {@code n} is negative. */
  private static String failing(String thrown) {
    return MODELS
        + "vj v(n: int64): string? {\n"
        + "  x: string = if (n lt 0) { err "
        + thrown
        + "; } else { \"ok\" };\n"
        + "  { x }\n"
        + "}\n";
  }

  @Test
  void acceptsErrorModelsAndFailingWithThem() {
    for (String thrown :
        List.of(
            "new NotFound(id = \"x\")",
            "new LookupError.Forbidden(key = \"k\")",
            "new LookupError.TooLate()")) {
      assertThat(diagnose(failing(thrown))).as(thrown).isEqualTo("[]");
    }
  }

  @Test
  void rejectsInvalidErrorModelsAndFailures() {
    record Case(String source, String expectedError) {}
    for (Case testCase :
        List.of(
            new Case(failing("\"boom\""), "'err' fails with an error model"),
            new Case(failing("new Card(number = \"1\")"), "not 'Card'"),
            new Case("package test;\n`val err E()\n", "is always a value model"),
            new Case("package test;\n`obj err E()\n", "is always a value model"),
            new Case(
                "package test;\n`val model Card(number: string)\n`union err U { Card; }\n",
                "can list only error models, but 'Card' is not one"))) {
      assertThat(diagnose(testCase.source()))
          .as(testCase.source())
          .contains(testCase.expectedError());
    }
  }
}
