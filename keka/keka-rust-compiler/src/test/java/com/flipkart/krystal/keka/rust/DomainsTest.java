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

/** Error domains: inference, what callers see, and what the compiler checks. */
class DomainsTest {

  private static final String ERRORS =
      """
      package test;
      err NotFound(id: string)
      err Invalid(reason: string)
      `union err LookupError { NotFound; Invalid; }
      `val model Holder(value: string?)
      `val model Keeper(value: string?<NotFound>)
      """;

  /** A vajram that is not public and fails with NotFound for a negative n. */
  private static final String FIND =
      "vj find(n: int64): string? {\n"
          + "  x: string = if (n lt 0) { err new NotFound(id = \"x\"); } else { \"ok\" };\n"
          + "  x\n"
          + "}\n";

  private static String diagnose(String source) {
    Diagnostics diagnostics = new Diagnostics();
    var parsed = new AstBuilder(diagnostics).buildSource(Path.of("domains.keka"), source);
    var vajrams = MethodDesugarer.desugar(parsed.vajrams(), parsed.models(), diagnostics);
    var table = SymbolTable.build(vajrams, parsed.annotationDefs(), parsed.models(), diagnostics);
    Resolver.validate(vajrams, table, diagnostics);
    return diagnostics.all().toString();
  }

  @Test
  void acceptsValidDomains() {
    for (String source :
        List.of(
            // Inferred for a vajram that is not public.
            FIND,
            // Declared, and covering the body.
            FIND.replace(": string?", ": string?<NotFound>"),
            FIND.replace(": string?", ": string?<LookupError>"),
            FIND.replace(": string?", ": string?<err>"),
            FIND.replace(": string?", ": string?<_>"),
            // A wider declared domain leaves room to grow.
            FIND.replace(": string?", ": string?<NotFound, Invalid>"),
            // A public now vajram's bare `T?` is nullable: fine when it raises nothing.
            "vj v(a: string): string? permit public { a }\n",
            // A public soon vajram declares its domain; delegation errors are never written.
            "vj v(a: string): string~<> permit public { a }\n",
            // Propagating a callee's errors into a declared domain that holds them.
            FIND
                + "vj caller(n: int64): string?<NotFound> permit public {\n"
                + "  r: string = find(n = n);\n"
                + "  r\n"
                + "}\n",
            // A handled facet adds nothing.
            FIND
                + "vj caller(n: int64): string?<> permit public {\n"
                + "  r: string? = find(n = n);\n"
                + "  r?default(\"\")\n"
                + "}\n",
            // A facet's written domain holds the callee's.
            FIND
                + "vj caller(n: int64): bool {\n"
                + "  r: string?<NotFound> = find(n = n);\n"
                + "  r?errorPresent()\n"
                + "}\n",
            // An input that accepts the errors passed to it.
            FIND
                + "vj sink(s: string?<NotFound>): bool { s?errorPresent() }\n"
                + "vj caller(n: int64): bool {\n"
                + "  r: string? = find(n = n);\n"
                + "  b: bool = sink(s = r);\n"
                + "  b\n"
                + "}\n",
            // A model field that holds the errors stored in it.
            FIND
                + "vj caller(n: int64): bool {\n"
                + "  r: string? = find(n = n);\n"
                + "  k: Keeper = new Keeper(value = r);\n"
                + "  true\n"
                + "}\n")) {
      assertThat(diagnose(ERRORS + source)).as(source).isEqualTo("[]");
    }
  }

  @Test
  void rejectsInvalidDomains() {
    record Case(String source, String expectedError) {}
    for (Case testCase :
        List.of(
            new Case(
                FIND.replace(": string?", ": string?<Invalid>"),
                "can fail with NotFound, which its domain <Invalid> does not hold"),
            new Case(
                FIND.replace(": string?", ": string?<>"),
                "can fail with NotFound, which its domain <> does not hold"),
            new Case(
                FIND.replace(": string? {", ": string? permit public {"),
                "a bare 'string?' on a public now vajram means '<>'"),
            new Case(
                "vj v(a: string): string~ permit public { a }\n",
                "Public vajram 'v' must declare its error domain"),
            new Case("vj v(a: int64; b: int64): int64?<> { a + b }\n", "can fail with Overflow"),
            new Case(
                "vj v(a: int64; b: int64): int64?<> { a div b }\n", "can fail with DivideByZero"),
            // Errors propagate through callers: inferred to a fixed point.
            new Case(
                FIND
                    + "vj middle(n: int64): string? { r: string = find(n = n); r }\n"
                    + "vj top(n: int64): string?<> { r: string = middle(n = n); r }\n",
                "'top' can fail with NotFound"),
            new Case(
                FIND
                    + "vj caller(n: int64): bool {\n"
                    + "  r: string?<Invalid> = find(n = n);\n"
                    + "  r?errorPresent()\n"
                    + "}\n",
                "'find' can also fail with NotFound"),
            new Case(
                FIND
                    + "vj sink(s: string?): bool { s?errorPresent() }\n"
                    + "vj caller(n: int64): bool {\n"
                    + "  r: string? = find(n = n);\n"
                    + "  b: bool = sink(s = r);\n"
                    + "  b\n"
                    + "}\n",
                "Input 's' of 'sink' accepts a value or nil, no errors"),
            new Case(
                FIND
                    + "vj caller(n: int64): bool {\n"
                    + "  r: string? = find(n = n);\n"
                    + "  h: Holder = new Holder(value = r);\n"
                    + "  true\n"
                    + "}\n",
                "Field 'value' of model 'Holder' holds a value or nil, no errors"),
            new Case(
                "vj v(a: string): string?<Missing> { a }\n",
                "'Missing' in domain <Missing> is not an error model"),
            new Case(
                "vj v(a: string): string?<OutOfMemory> { a }\n",
                "'OutOfMemory' is a nonlocal error"),
            new Case("vj v(a: string?<_>): string { \"\" }\n", "cannot infer its domain"),
            new Case("`val model M(x: string?<_>)\n", "cannot infer its domain"),
            new Case("err Overflow()\n", "clashes with the language's error model"))) {
      assertThat(diagnose(ERRORS + testCase.source()))
          .as(testCase.source())
          .contains(testCase.expectedError());
    }
  }
}
