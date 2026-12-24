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

/** Tagged unions, {@code isa} and conditionals: what the compiler accepts, and what it rejects. */
class UnionsTest {

  private static final String MODELS =
      """
      package test;
      `val model Card(number: string)
      `val model Upi(vpa: string)
      `obj model Socket(host: string)
      `val `union model Payment { Card; Upi; Cash(amount: int64); Unknown(); }
      `val `union model Txn { Payment; Refund(amount: int64); }
      err Negative()
      """;

  private static String diagnose(String source) {
    Diagnostics diagnostics = new Diagnostics();
    var parsed = new AstBuilder(diagnostics).buildSource(Path.of("unions.keka"), source);
    var vajrams = MethodDesugarer.desugar(parsed.vajrams(), parsed.models(), diagnostics);
    var table = SymbolTable.build(vajrams, parsed.annotationDefs(), parsed.models(), diagnostics);
    Resolver.validate(vajrams, table, diagnostics);
    return diagnostics.all().toString();
  }

  /**
   * A vajram over a Payment {@code p}, a Txn {@code t}, an int64 {@code n} and a bool {@code b},
   * whose field {@code x} of type {@code type} is {@code body}. {@code errable} makes it {@code :
   * string?}.
   */
  private static String vajram(String type, String body, boolean errable) {
    return MODELS
        + "vj v(p: Payment; t: Txn; n: int64; b: bool): string"
        + (errable ? "?" : "")
        + " {\n"
        + "  x: "
        + type
        + " = "
        + body
        + ";\n"
        + "  { \"done\" }\n"
        + "}\n";
  }

  private static String vajram(String type, String body) {
    return vajram(type, body, false);
  }

  @Test
  void acceptsUnionsAndConditionals() {
    for (String[] valid :
        List.of(
            new String[] {
              "string",
              "if (p isa c: Card) { c.number } u: Upi) { u.vpa } Cash) { \"\" } Unknown) {"
                  + " \"\" }"
            },
            new String[] {"string", "if (p isa c: Card) { c.number } else { \"other\" }"},
            new String[] {"int64", "if (p isa c: Cash) { c.amount } else { 0 }"},
            new String[] {
              "string",
              "if (t isa q: Payment) { if (q isa Card) { \"card\" } else { \"paid\" } } Refund)"
                  + " { \"refund\" }"
            },
            new String[] {
              "string", "if (t isa Card) { \"card\" } Payment) { \"other\" } Refund) { \"r\" }"
            },
            new String[] {"string", "if (p not isa Cash) { \"x\" } Upi) { \"y\" } else { \"z\" }"},
            new String[] {"string", "if (p isa c: Card) { c.number } _) { \"other\" }"},
            new String[] {
              "int64",
              "if (p isa c: Cash) { c.amount } other: _) { if (other isa Card) { 1 } else { 2 } }"
            },
            new String[] {"bool", "p same new Card(number = \"1\")"},
            new String[] {"bool", "n same 1"},
            new String[] {"bool", "n not same 1"},
            new String[] {"string", "if (n ge 8) { \"high\" } 4) { \"mid\" } else { \"low\" }"},
            new String[] {"string", "if (n not eq 0) { \"some\" } else { \"none\" }"},
            new String[] {"string", "if (b) { \"yes\" } else { \"no\" }"},
            new String[] {"string", "if (n ge 0 and n le 10) { \"in\" } else { \"out\" }"},
            new String[] {"string", "if (b) { y: string = \"yes\"; y } else { \"no\" }"},
            new String[] {"bool", "p isa Card"},
            new String[] {"bool", "p not isa Cash and n gt 0"},
            new String[] {"Payment", "new Card(number = \"1\")"},
            new String[] {"Payment", "new Payment.Cash(amount = 5)"},
            new String[] {"Txn", "p"},
            new String[] {"bool", "p eq new Card(number = \"1\")"},
            new String[] {
              "string",
              "if (p isa c: Card) { if (n gt 0) { c.number } else { \"\" } } else { \"\" }"
            })) {
      assertThat(diagnose(vajram(valid[0], valid[1]))).as(valid[1]).isEqualTo("[]");
    }
    assertThat(
            diagnose(vajram("string", "if (n lt 0) { err new Negative(); } else { \"ok\" }", true)))
        .isEqualTo("[]");
  }

  @Test
  void rejectsInvalidUnionDeclarations() {
    record Case(String declaration, String expectedError) {}
    for (Case testCase :
        List.of(
            new Case("`val `union model U(a: int64)", "lists its variants in braces"),
            new Case("`val model U { Card; }", "must be declared `union"),
            new Case("`val `union model U { }", "has no variants"),
            new Case("`val `union model U { Crad; }", "Unknown model 'Crad'"),
            new Case("`val `union model U { Card; Card; }", "lists 'Card' more than once"),
            new Case(
                "`val `union model U { Card; Payment; }",
                "'Card' is a variant of union 'U' more than once"),
            new Case("`val `union model U { U; }", "contains itself"),
            new Case("`val `union model A { B; } `val `union model B { A; }", "contains itself"),
            new Case("`val `union model U { Socket; }", "cannot have object model 'Socket'"),
            new Case("`val `union model U { Cash(n: int64); Payment; }", "share the name 'Cash'"),
            new Case("`union model U { Card; }", "must declare its kind"))) {
      assertThat(diagnose(MODELS + testCase.declaration() + "\n"))
          .as(testCase.declaration())
          .contains(testCase.expectedError());
    }
  }

  @Test
  void rejectsInvalidConditionals() {
    record Case(String type, String body, String expectedError) {}
    for (Case testCase :
        List.of(
            new Case(
                "string",
                "if (p isa c: Card) { c.number } u: Upi) { u.vpa }",
                "does not cover variant(s) Cash, Unknown"),
            new Case(
                "string",
                "if (p isa Card) { \"\" } Card) { \"\" } else { \"\" }",
                "can never match"),
            new Case(
                "string",
                "if (t isa Payment) { \"\" } Card) { \"\" } Refund) { \"\" }",
                "can never match"),
            new Case(
                "string",
                "if (p isa Card) { \"\" } Upi) { \"\" } Cash) { \"\" } Unknown) { \"\" } else"
                    + " { \"\" }",
                "'else' block can never run"),
            new Case(
                "string", "if (p isa Refund) { \"\" } else { \"\" }", "has no variant 'Refund'"),
            new Case("string", "if (p isa u: Unknown) { \"\" } else { \"\" }", "nothing to bind"),
            new Case(
                "string",
                "if (p not isa c: Card) { c.number } else { \"\" }",
                "cannot name one's value"),
            new Case("string", "if (p not isa Card) { \"\" }", "must end with an 'else'"),
            new Case(
                "string", "if (n isa Card) { \"\" } else { \"\" }", "must be a union, not 'int64'"),
            new Case(
                "string",
                "if (p isa c: Card) { \"\" } else { \"\" }",
                "'c' is bound but never used"),
            new Case(
                "string",
                "if (p isa c: Card) { c.number } other: _) { \"\" }",
                "'other' is bound but never used"),
            new Case(
                "string",
                "if (p isa c: Card) { c.number } _) { \"\" } Upi) { \"\" }",
                "must be the last"),
            new Case(
                "string",
                "if (p isa c: Card) { c.number } _) { \"\" } else { \"\" }",
                "'else' block can never run"),
            new Case(
                "string",
                "if (p isa c: Card) { c.number } Upi: _) { \"\" }",
                "binding is named like model 'Upi'"),
            new Case(
                "string",
                "if (p isa Card) { \"\" } Upi) { \"\" } Cash) { \"\" } Unknown) {"
                    + " \"\" } _) { \"\" }",
                "catch-all arm '_)' can never match"),
            new Case("bool", "p same 1", "same type"),
            new Case("string", "if (n ge 8) { \"high\" }", "must end with an 'else'"),
            new Case("string", "if (b) { \"yes\" }", "must end with an 'else'"),
            new Case("string", "if (n) { \"yes\" } else { \"no\" }", "must be a bool, not 'int64'"),
            new Case(
                "string",
                "if (b and n ge 8) { \"a\" } 4) { \"b\" } else { \"c\" }",
                "top-level operator"),
            new Case(
                "string",
                "if (n ge 8) { \"a\" } m: k) { \"b\" } else { \"c\" }",
                "Only an arm of an 'isa' test can bind"),
            new Case("string", "if (n ge \"8\") { \"high\" } else { \"low\" }", "same type"),
            new Case("string", "if (n ge 8) { \"high\" } else { 0 }", "give different types"),
            new Case("bool", "p isa c: Card", "only as the condition of an 'if' arm"),
            new Case("bool", "p isa Refund", "has no variant 'Refund'"),
            new Case(
                "string",
                "if (n lt 0) { err new Negative(); } else { \"ok\" }",
                "cannot fail with 'err'"),
            new Case("Payment", "new Payment(amount = 5)", "cannot be created with 'new'"),
            new Case(
                "Payment", "new Payment.Refund(amount = 5)", "Unknown model 'Payment.Refund'"))) {
      assertThat(diagnose(vajram(testCase.type(), testCase.body())))
          .as(testCase.body())
          .contains(testCase.expectedError());
    }
  }
}
