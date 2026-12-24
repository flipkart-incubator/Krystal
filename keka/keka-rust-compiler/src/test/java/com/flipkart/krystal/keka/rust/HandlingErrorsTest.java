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

/** Handling errable values with {@code if (x? isa ...)}: what the compiler accepts and rejects. */
class HandlingErrorsTest {

  /**
   * {@code find} fails with NotFound or Invalid (its domain); {@code open} has an open domain. A
   * vajram {@code v} handles {@code r}, a result of {@code find}, and {@code o}, one of {@code
   * open}, in its field {@code x}.
   */
  private static final String PRELUDE =
      """
      package test;
      `val model Card(number: string)
      err NotFound(id: string)
      err Invalid(reason: string)
      `union err LookupError { NotFound; Invalid; }
      vj find(n: int64): string? {
        x: string = if (n lt 0) { err new NotFound(id = "x"); } else { "ok" };
        y: string = if (n gt 9) { err new Invalid(reason = "big"); } else { x };
        y
      }
      vj open(n: int64): string?<err> { "ok" }
      """;

  private static String vajram(String body, boolean errable) {
    return PRELUDE
        + "vj v(n: int64): string"
        + (errable ? "?" : "")
        + " {\n"
        + "  r: string? = find(n = n);\n"
        + "  o: string? = open(n = n);\n"
        + "  x: string = "
        + body
        + ";\n"
        + "  { x }\n"
        + "}\n";
  }

  private static String diagnose(String source) {
    Diagnostics diagnostics = new Diagnostics();
    var parsed = new AstBuilder(diagnostics).buildSource(Path.of("handling.keka"), source);
    var vajrams = MethodDesugarer.desugar(parsed.vajrams(), parsed.models(), diagnostics);
    var table = SymbolTable.build(vajrams, parsed.annotationDefs(), parsed.models(), diagnostics);
    Resolver.validate(vajrams, table, diagnostics);
    return diagnostics.all().toString();
  }

  @Test
  void acceptsHandlingIfs() {
    record Case(String body, boolean errable) {}
    for (Case testCase :
        List.of(
            new Case(
                "if (r? isa err { n: NotFound) { n.id } Invalid) { \"\" } } s: string) { s }"
                    + " nil) { \"\" }",
                false),
            new Case(
                "if (r? isa err { e: LookupError) { if (e isa NotFound) { \"nf\" } else { \"inv\" } } } s: string) { s } nil) { \"\" }",
                false),
            new Case("if (r? isa err { _) { \"\" } } s: string) { s } nil) { \"\" }", false),
            new Case("if (r? isa err { e: _) { err e; } } s: string) { s } nil) { \"\" }", true),
            new Case("if (o? isa err { _) { \"\" } } v: _) { v } nil) { \"\" }", false),
            new Case("if (r? isa s: string) { s } else { \"none\" }", false),
            new Case("if (r? isa err { NotFound) { \"\" } } else { \"other\" }", false),
            // Naming a nonlocal error is allowed, and never needed for exhaustiveness.
            new Case(
                "if (r? isa err { OutOfMemory) { \"\" } LookupError) { \"\" } } s: string) {"
                    + " s } nil) { \"\" }",
                false))) {
      assertThat(diagnose(vajram(testCase.body(), testCase.errable())))
          .as(testCase.body())
          .isEqualTo("[]");
    }
  }

  @Test
  void rejectsInvalidHandlingIfs() {
    record Case(String body, String expectedError) {}
    for (Case testCase :
        List.of(
            new Case(
                "if (r? isa err { NotFound) { \"\" } } s: string) { s } nil) { \"\" }",
                "does not cover error(s) Invalid"),
            new Case(
                "if (r? isa err { LookupError) { \"\" } } s: string) { s }", "does not cover nil"),
            new Case(
                "if (r? isa err { LookupError) { \"\" } } nil) { \"\" }",
                "does not cover the value"),
            new Case(
                "if (o? isa err { NotFound) { \"\" } } v: _) { v } nil) { \"\" }",
                "its domain is open: add a catch-all"),
            new Case(
                "if (r? isa err { Overflow) { \"\" } } else { \"\" }",
                "'Overflow' can never match: r? cannot fail with it"),
            new Case(
                "if (r? isa err { LookupError) { \"\" } NotFound) { \"\" } } else { \"\" }",
                "earlier arms already take it"),
            new Case(
                "if (r? isa err { LookupError) { \"\" } } s: string) { s } nil) { \"\" } else {"
                    + " \"\" }",
                "'else' block can never run"),
            new Case(
                "if (r? isa err { LookupError) { \"\" } _) { \"\" } } s: string) { s } nil) {"
                    + " \"\" }",
                "catch-all error arm can never match"),
            new Case("if (n? isa v: _) { \"\" } else { \"\" }", "needs an errable value"),
            new Case("if (r? isa c: Card) { c.number } else { \"\" }", "names the value's type"),
            new Case(
                "if (r? isa err { n: NotFound) { \"\" } } else { \"\" }", "'n' is bound but never"),
            new Case(
                "if (r? isa err { _) { \"\" } NotFound) { \"\" } } else { \"\" }",
                "must be the last in the 'err' group"),
            new Case(
                "if (r? isa err { Card) { \"\" } } else { \"\" }",
                "'Card' in the 'err' group is not an error model"),
            new Case(
                "if (r? isa err { e: _) { err e; } } s: string) { s } nil) { \"\" }",
                "cannot fail with 'err'"))) {
      assertThat(diagnose(vajram(testCase.body(), false)))
          .as(testCase.body())
          .contains(testCase.expectedError());
    }
  }
}
