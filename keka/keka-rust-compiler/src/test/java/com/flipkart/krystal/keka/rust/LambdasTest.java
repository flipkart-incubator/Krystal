package com.flipkart.krystal.keka.rust;

import static org.assertj.core.api.Assertions.assertThat;

import com.flipkart.krystal.keka.rust.ast.DepInputResolver;
import com.flipkart.krystal.keka.rust.ast.Expr;
import com.flipkart.krystal.keka.rust.ast.LogicBlock;
import com.flipkart.krystal.keka.rust.ast.OutputBlock;
import com.flipkart.krystal.keka.rust.ast.ParsedSource;
import com.flipkart.krystal.keka.rust.ast.Statement;
import com.flipkart.krystal.keka.rust.ast.TypeRef;
import com.flipkart.krystal.keka.rust.diag.Diagnostics;
import com.flipkart.krystal.keka.rust.parse.AstBuilder;
import com.flipkart.krystal.keka.rust.resolve.MethodDesugarer;
import com.flipkart.krystal.keka.rust.resolve.Resolver;
import com.flipkart.krystal.keka.rust.resolve.SymbolTable;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Lambda syntax: {@code vj (inputs) body}. Each case parses an expression written as a vajram's
 * output block and compares the tree, printed compactly: a lambda as {@code vj(inputs)[body]},
 * binary operators in parentheses, and a block as {@code {statement; ...; value}}.
 */
class LambdasTest {

  private static ParsedSource parse(String expression, Diagnostics diagnostics) {
    String source =
        """
        package test;
        vj v(s: string; a: int64; b: int64): string {
          { %s }
        }
        """
            .formatted(expression);
    return new AstBuilder(diagnostics).buildSource(Path.of("lambdas.keka"), source);
  }

  /** The printed tree of {@code expression}, after checking that it parses without errors. */
  private static String tree(String expression) {
    Diagnostics diagnostics = new Diagnostics();
    ParsedSource parsed = parse(expression, diagnostics);
    assertThat(diagnostics.all()).as(expression).isEmpty();
    OutputBlock output = parsed.vajrams().get(0).vajram().outputBlock();
    if (output instanceof OutputBlock.Delegate delegate) {
      // A single call with named arguments is a dependency invocation.
      List<String> resolvers = new java.util.ArrayList<>();
      for (DepInputResolver resolver : delegate.invocation().resolvers()) {
        var stat = (DepInputResolver.Stat) resolver;
        resolvers.add(
            stat.targetInputs().get(0)
                + " = "
                + (stat.isMutableBorrow(0) ? "lend " : "")
                + show(stat.values().get(0)));
      }
      return delegate.invocation().vajramName() + "(" + String.join("; ", resolvers) + ")";
    }
    return show(((OutputBlock.Logic) output).body().yield().values().get(0));
  }

  private static String errors(String expression) {
    Diagnostics diagnostics = new Diagnostics();
    parse(expression, diagnostics);
    return diagnostics.all().toString();
  }

  // ---------------------------------------------------------------------------------------------
  // The examples of the design

  @Test
  void noInputsAndAnExpressionBody() {
    assertThat(tree("vj now()")).isEqualTo("vj()[now()]");
  }

  @Test
  void oneInput() {
    assertThat(tree("vj(x) x mul 2")).isEqualTo("vj(x)[(x * 2)]");
  }

  @Test
  void twoInputs() {
    assertThat(tree("vj(a, b) a + b")).isEqualTo("vj(a, b)[(a + b)]");
  }

  @Test
  void noInputsAndABlockBody() {
    assertThat(tree("vj { log(a); save(a) }")).isEqualTo("vj(){log(a); save(a)}");
  }

  @Test
  void oneInputAndABlockBody() {
    assertThat(tree("vj(x) { log(x); save(x) }")).isEqualTo("vj(x){log(x); save(x)}");
  }

  @Test
  void emptyInputListBeforeAParenthesizedBody() {
    assertThat(tree("vj () (a + b)")).isEqualTo("vj()[(a + b)]");
  }

  @Test
  void parenRightAfterVjIsTheInputList() {
    assertThat(tree("vj (a) neg b")).isEqualTo("vj(a)[neg(b)]");
  }

  @Test
  void parenWithOrWithoutSpaceOpensTheInputList() {
    assertThat(tree("vj(a) neg b")).isEqualTo(tree("vj (a) neg b"));
    assertThat(tree("vj() (a + b)")).isEqualTo(tree("vj () (a + b)"));
  }

  @Test
  void parenthesizedBodyWithoutAnInputListFails() {
    assertThat(errors("vj (a + b)"))
        .contains("A '(' right after 'vj' opens the lambda's input list")
        .contains("'vj () (a + b)'");
  }

  @Test
  void parenthesizedLiteralBodyWithoutAnInputListFails() {
    assertThat(errors("vj (1 + 2)")).contains("'vj () (1 + 2)'");
  }

  @Test
  void parenthesizedBodyErrorIsReportedOnce() {
    assertThat(errors("vj (a + b mul (a sub b))"))
        .contains("'vj () (a + b mul (a sub b))'")
        .doesNotContain("mismatched input")
        .doesNotContain("extraneous input");
  }

  // ---------------------------------------------------------------------------------------------
  // The body runs as far as an expression can

  @Test
  void bodyTakesTheWholeExpression() {
    assertThat(tree("vj (a) a + b mul 2 eq a")).isEqualTo("vj(a)[((a + (b * 2)) == a)]");
  }

  @Test
  void lineBreaksDoNotEndTheBody() {
    assertThat(tree("vj (a)\n  a\n  + b")).isEqualTo("vj(a)[(a + b)]");
  }

  @Test
  void negBindsTighterThanBinaryOperators() {
    assertThat(tree("vj (a) neg a + b")).isEqualTo("vj(a)[(neg(a) + b)]");
  }

  // ---------------------------------------------------------------------------------------------
  // Nested lambdas and lambdas as call arguments

  @Test
  void nestedLambdas() {
    assertThat(tree("vj (x) vj (y) x + y")).isEqualTo("vj(x)[vj(y)[(x + y)]]");
    assertThat(tree("vj { vj (y) y }")).isEqualTo("vj(){vj(y)[y]}");
    assertThat(tree("vj (x) { f(vj (y) x + y) }")).isEqualTo("vj(x){f(vj(y)[(x + y)])}");
  }

  @Test
  void lambdasAsPositionalArguments() {
    assertThat(tree("s.fold(0, vj (sum, c) sum + c)"))
        .isEqualTo("s.fold(0, vj(sum, c)[(sum + c)])");
    assertThat(tree("s.apply(vj (x) x, vj (y) y)")).isEqualTo("s.apply(vj(x)[x], vj(y)[y])");
    assertThat(tree("f(vj now())")).isEqualTo("f(vj()[now()])");
  }

  @Test
  void lambdasAsNamedArguments() {
    assertThat(tree("f(x = 5; g = vj (n) n mul 2)")).isEqualTo("f(x = 5; g = vj(n)[(n * 2)])");
  }

  // ---------------------------------------------------------------------------------------------
  // Types

  @Test
  void typedInputs() {
    assertThat(tree("vj (x: int32) x mul 2")).isEqualTo("vj(x: int32)[(x * 2)]");
    assertThat(tree("vj (a: int32, b) a + b")).isEqualTo("vj(a: int32, b)[(a + b)]");
    assertThat(tree("vj (xs: List<int32>) xs")).isEqualTo("vj(xs: List<int32>)[xs]");
  }

  @Test
  void outputTypeWithABlockBody() {
    assertThat(tree("vj (x: int32): int32 { x mul 2 }")).isEqualTo("vj(x: int32): int32{(x * 2)}");
    assertThat(tree("vj (): int32 { a + b }")).isEqualTo("vj(): int32{(a + b)}");
    assertThat(tree("vj: int32 { a + b }")).isEqualTo("vj(): int32{(a + b)}");
  }

  @Test
  void outputTypeWithAnExpressionBodyFails() {
    assertThat(errors("vj (x: int32): int32 x mul 2"))
        .contains("A lambda with a written output type takes a block body: write '{ ");
  }

  @Test
  void mutatingLambdas() {
    assertThat(tree("*vj (i) { a + i }")).isEqualTo("*vj(i){(a + i)}");
    assertThat(tree("*vj (i: int64): void { a + i }")).isEqualTo("*vj(i: int64): void{(a + i)}");
    assertThat(tree("f(*vj (i) i)")).isEqualTo("f(*vj(i)[i])");
  }

  @Test
  void mutatingLambdaAsANamedArgumentIsNotALend() {
    assertThat(tree("f(g = *vj (i) i)")).isEqualTo("f(g = *vj(i)[i])");
  }

  @Test
  void lambdaTypes() {
    Diagnostics diagnostics = new Diagnostics();
    ParsedSource parsed =
        new AstBuilder(diagnostics)
            .buildSource(
                Path.of("types.keka"),
                """
                package test;
                vj apply(x: int32; f: vj (n: int32): int32; g: *vj (i: Item): void;
                    h: vj (): vj (y: int32): int32): int32 {
                  { x }
                }
                """);
    assertThat(diagnostics.all()).isEmpty();
    var inputs = parsed.vajrams().get(0).vajram().inputs();
    assertThat(showType(inputs.get(1).type())).isEqualTo("vj(n: int32): int32");
    assertThat(showType(inputs.get(2).type())).isEqualTo("*vj(i: Item): void");
    assertThat(showType(inputs.get(3).type())).isEqualTo("vj(): vj(y: int32): int32");
  }

  // ---------------------------------------------------------------------------------------------
  // Through the resolver

  @Test
  void lambdasPassTheResolver() {
    Diagnostics diagnostics = new Diagnostics();
    var parsed =
        new AstBuilder(diagnostics)
            .buildSource(
                Path.of("resolve.keka"),
                """
                package test;
                vj v(s: string; a: int64): string {
                  { s.apply(vj (x) x + a, vj (y: int64): int64 { neg y }) }
                }
                """);
    var vajrams = MethodDesugarer.desugar(parsed.vajrams(), parsed.models(), diagnostics);
    var table = SymbolTable.build(vajrams, parsed.annotationDefs(), parsed.models(), diagnostics);
    Resolver.validate(vajrams, table, diagnostics);
    assertThat(diagnostics.all()).isEmpty();
  }

  @Test
  void negNeedsANumber() {
    Diagnostics diagnostics = new Diagnostics();
    var parsed =
        new AstBuilder(diagnostics)
            .buildSource(
                Path.of("neg.keka"),
                """
                package test;
                vj v(s: string): string {
                  x: string = neg s;
                  { x }
                }
                """);
    var vajrams = MethodDesugarer.desugar(parsed.vajrams(), parsed.models(), diagnostics);
    var table = SymbolTable.build(vajrams, parsed.annotationDefs(), parsed.models(), diagnostics);
    Resolver.validate(vajrams, table, diagnostics);
    assertThat(diagnostics.all().toString()).contains("'neg' needs a number, not 'string'");
  }

  // ---------------------------------------------------------------------------------------------
  // Printing

  private static String show(Expr expr) {
    if (expr instanceof Expr.Lambda lambda) {
      String inputs =
          lambda.inputs().stream()
              .map(
                  input ->
                      input.type() == null
                          ? input.name()
                          : input.name() + ": " + showType(input.type()))
              .collect(Collectors.joining(", "));
      return (lambda.mutating() ? "*" : "")
          + "vj("
          + inputs
          + ")"
          + (lambda.output() == null ? "" : ": " + showType(lambda.output()))
          + (lambda.blockBody()
              ? showBlock(lambda.body())
              : "[" + show(lambda.body().yield().values().get(0)) + "]");
    } else if (expr instanceof Expr.VarUse use) {
      return use.name();
    } else if (expr instanceof Expr.IntLiteral literal) {
      return literal.text();
    } else if (expr instanceof Expr.Neg neg) {
      return "neg(" + show(neg.operand()) + ")";
    } else if (expr instanceof Expr.BinaryOp binary) {
      return "(" + show(binary.left()) + " " + binary.operator() + " " + show(binary.right()) + ")";
    } else if (expr instanceof Expr.FuncChain chain) {
      return chain.calls().stream().map(LambdasTest::show).collect(Collectors.joining("."));
    } else if (expr instanceof Expr.ChainedCall chained) {
      return show(chained.target()) + "." + show(chained.call());
    } else if (expr instanceof Expr.Call call) {
      List<String> args = call.args().stream().map(LambdasTest::show).toList();
      if (call.named()) {
        List<String> named = new java.util.ArrayList<>();
        for (int i = 0; i < args.size(); i++) {
          named.add(call.argNames().get(i) + " = " + args.get(i));
        }
        return call.name() + "(" + String.join("; ", named) + ")";
      }
      return call.name() + "(" + String.join(", ", args) + ")";
    }
    return expr.toString();
  }

  private static String showBlock(LogicBlock block) {
    List<String> parts = new java.util.ArrayList<>();
    for (Statement statement : block.statements()) {
      if (statement instanceof Statement.Expression expression) {
        parts.add(show(expression.value()));
      } else {
        parts.add(statement.toString());
      }
    }
    if (block.yield() != null) {
      block.yield().values().forEach(value -> parts.add(show(value)));
    }
    return "{" + String.join("; ", parts) + "}";
  }

  private static String showType(TypeRef type) {
    if (type.vajramType() != null) {
      return (type.mutable() ? "*" : "")
          + "vj("
          + type.vajramType().inputs().stream()
              .map(input -> input.name() + ": " + showType(input.type()))
              .collect(Collectors.joining(", "))
          + "): "
          + showType(type.vajramType().output());
    }
    return type.typeArgs().isEmpty()
        ? type.name()
        : type.name()
            + "<"
            + type.typeArgs().stream().map(LambdasTest::showType).collect(Collectors.joining(", "))
            + ">";
  }
}
