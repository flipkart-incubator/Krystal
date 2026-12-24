package com.flipkart.krystal.keka.rust.resolve;

import static com.flipkart.krystal.keka.rust.resolve.OperatorValidator.describe;

import com.flipkart.krystal.keka.rust.ast.ComputedFacet;
import com.flipkart.krystal.keka.rust.ast.Dependency;
import com.flipkart.krystal.keka.rust.ast.Expr;
import com.flipkart.krystal.keka.rust.ast.Field;
import com.flipkart.krystal.keka.rust.ast.OutputBlock;
import com.flipkart.krystal.keka.rust.ast.SourceLocation;
import com.flipkart.krystal.keka.rust.ast.TypeRef;
import com.flipkart.krystal.keka.rust.ast.VajramFile;
import com.flipkart.krystal.keka.rust.diag.Diagnostics;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Checks the types of lambdas (see "Lambdas" in the spec): every input has a type, written or taken
 * from the function type expected where the lambda is written; written types match that type
 * exactly; a {@code *vj} lambda is not given where a {@code vj} one is expected; the body's value
 * fits the output; and a body that fails has an errable output. Calls in a lambda's body follow the
 * rules of logic blocks, which {@link InlineCallValidator} checks.
 */
final class LambdaValidator {

  private final Diagnostics diagnostics;
  private final ExprTypes types;

  private LambdaValidator(VajramFile file, SymbolTable table, Diagnostics diagnostics) {
    this.diagnostics = diagnostics;
    this.types = new ExprTypes(table, file);
  }

  static void validate(List<VajramFile> files, SymbolTable table, Diagnostics diagnostics) {
    for (VajramFile file : files) {
      new LambdaValidator(file, table, diagnostics).validate(file);
    }
  }

  private void validate(VajramFile file) {
    for (ComputedFacet facet : file.vajram().computedFacets()) {
      if (facet instanceof Field field) {
        ExprWalker.walk(field.value(), expr -> check(expr, field.location()));
      } else if (facet instanceof Dependency dependency) {
        ExprWalker.walk(dependency.invocation(), expr -> check(expr, dependency.location()));
      }
    }
    SourceLocation location = file.vajram().location();
    if (file.vajram().outputBlock() instanceof OutputBlock.Logic logic) {
      ExprWalker.walk(logic.body(), expr -> check(expr, location));
    } else if (file.vajram().outputBlock() instanceof OutputBlock.Delegate delegate) {
      ExprWalker.walk(delegate.invocation(), expr -> check(expr, location));
    }
  }

  private void check(Expr expr, SourceLocation location) {
    if (!(expr instanceof Expr.Lambda lambda)) {
      return;
    }
    TypeRef expected = types.expectedType(lambda);
    if (expected != null && expected.vajramType() == null) {
      diagnostics.error(
          location, "A lambda is given where '" + describe(expected) + "' is expected");
      return;
    }
    TypeRef.VajramType shape = expected == null ? null : expected.vajramType();
    if (shape != null && shape.inputs().size() != lambda.inputs().size()) {
      diagnostics.error(
          location,
          "This lambda takes "
              + count(lambda.inputs().size())
              + ", but '"
              + describe(expected)
              + "' is expected here, which takes "
              + count(shape.inputs().size()));
      return;
    }
    checkInputs(lambda, shape, expected, location);
    if (shape != null && lambda.mutating() && !expected.mutable()) {
      diagnostics.error(
          location,
          "A '*vj' lambda mutates what it captures, so it cannot be given where '"
              + describe(expected)
              + "' is expected: that needs a 'vj' lambda");
    }
    checkOutput(lambda, shape, expected, location);
  }

  private void checkInputs(
      Expr.Lambda lambda,
      TypeRef.@Nullable VajramType shape,
      @Nullable TypeRef expected,
      SourceLocation location) {
    for (int i = 0; i < lambda.inputs().size(); i++) {
      Expr.Lambda.Input input = lambda.inputs().get(i);
      if (types.inputType(input) == null) {
        diagnostics.error(
            location,
            "Lambda input '"
                + input.writtenName()
                + "' has no type: write it ('vj ("
                + input.writtenName()
                + ": Type) ...'), or give the lambda where a function type is expected");
        continue;
      }
      TypeRef wanted = shape == null ? null : shape.inputs().get(i).type();
      if (input.type() != null && wanted != null && !ExprTypes.sameType(input.type(), wanted)) {
        diagnostics.error(
            location,
            "Lambda input '"
                + input.writtenName()
                + "' is written '"
                + describe(input.type())
                + "', but '"
                + describe(expected)
                + "' is expected here: a lambda's types must match the expected type exactly");
      }
    }
  }

  private void checkOutput(
      Expr.Lambda lambda,
      TypeRef.@Nullable VajramType shape,
      @Nullable TypeRef expected,
      SourceLocation location) {
    TypeRef wanted = shape == null ? null : shape.output();
    if (lambda.output() != null && wanted != null && !ExprTypes.sameType(lambda.output(), wanted)) {
      diagnostics.error(
          location,
          "This lambda's output is written '"
              + describe(lambda.output())
              + "', but '"
              + describe(expected)
              + "' is expected here: a lambda's types must match the expected type exactly");
      return;
    }
    TypeRef output = lambda.output() != null ? lambda.output() : wanted;
    if (output == null) {
      return;
    }
    String failure = types.failure(lambda);
    if (failure != null && !output.errable()) {
      diagnostics.error(
          location,
          "This lambda can fail ("
              + failure
              + "), so its output must be errable: '"
              + describe(output)
              + "?'");
    }
    var yield = lambda.body().yield();
    if ("void".equals(output.name()) || yield == null || yield.values().size() != 1) {
      return;
    }
    Expr value = yield.values().get(0);
    if (!types.fits(value, output)) {
      TypeRef given = types.typeOf(value);
      diagnostics.error(
          location,
          "This lambda gives '"
              + (given == null ? "?" : describe(given))
              + "', but its output is '"
              + describe(output)
              + "'");
    }
  }

  private static String count(int inputs) {
    return inputs == 1 ? "1 input" : inputs + " inputs";
  }
}
