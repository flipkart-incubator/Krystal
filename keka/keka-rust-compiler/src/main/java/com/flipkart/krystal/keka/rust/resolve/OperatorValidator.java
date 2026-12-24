package com.flipkart.krystal.keka.rust.resolve;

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
 * Checks operators (see "Operators" in the language spec) wherever Keka knows the operand types:
 * both operands have the same type with no implicit conversion, no operand is errable, each
 * operator gets operands it is defined for, and integer {@code +}, {@code sub} and {@code mul} -
 * which fail the element on overflow - appear only in an errable vajram's facets or output.
 */
final class OperatorValidator {

  private final VajramFile file;
  private final SymbolTable table;
  private final Diagnostics diagnostics;
  private final ExprTypes types;

  /** Expressions in lambda bodies: their overflow is the lambda's (checked by LambdaValidator). */
  private final java.util.Set<Expr> insideLambdas;

  private OperatorValidator(VajramFile file, SymbolTable table, Diagnostics diagnostics) {
    this.file = file;
    this.table = table;
    this.diagnostics = diagnostics;
    this.types = new ExprTypes(table, file);
    this.insideLambdas = ExprWalker.insideLambdas(file.vajram());
  }

  static void validate(List<VajramFile> files, SymbolTable table, Diagnostics diagnostics) {
    for (VajramFile file : files) {
      new OperatorValidator(file, table, diagnostics).validate();
    }
  }

  private enum Site {
    FACET,
    RESOLVER,
    OUTPUT
  }

  private void validate() {
    for (ComputedFacet facet : file.vajram().computedFacets()) {
      if (facet instanceof Field field) {
        ExprWalker.walk(field.value(), expr -> check(expr, Site.FACET, field.location()));
      } else if (facet instanceof Dependency dependency) {
        ExprWalker.walk(
            dependency.invocation(),
            expr -> check(expr, Site.RESOLVER, dependency.invocation().location()));
      }
    }
    SourceLocation location = file.vajram().location();
    if (file.vajram().outputBlock() instanceof OutputBlock.Logic logic) {
      ExprWalker.walk(logic.body(), expr -> check(expr, Site.OUTPUT, location));
    } else if (file.vajram().outputBlock() instanceof OutputBlock.Delegate delegate) {
      ExprWalker.walk(delegate.invocation(), expr -> check(expr, Site.RESOLVER, location));
    }
  }

  private void check(Expr expr, Site site, SourceLocation location) {
    if (expr instanceof Expr.If conditional
        && !conditional.isCondition()
        && !conditional.isVariantTest()
        && !conditional.isHandle()) {
      // Each arm compares the subject with its right-hand side.
      for (Expr.IfArm arm : conditional.arms()) {
        check(ExprTypes.comparison(conditional, arm), site, location);
      }
      return;
    }
    if (expr instanceof Expr.Not not) {
      TypeRef operand = types.typeOf(not.operand());
      if (operand != null && !ExprTypes.isNamed(operand, "bool")) {
        diagnostics.error(location, "'not' needs a bool, not '" + describe(operand) + "'");
      }
      return;
    }
    if (expr instanceof Expr.Neg neg) {
      TypeRef operand = types.typeOf(neg.operand());
      if (operand != null && (operand.errable() || !ExprTypes.isNumeric(operand))) {
        diagnostics.error(location, "'neg' needs a number, not '" + describe(operand) + "'");
      }
      return;
    }
    if (!(expr instanceof Expr.BinaryOp binary) || !isOperator(binary.operator())) {
      return;
    }
    String keyword = keyword(binary.operator());
    @Nullable TypeRef[] operands = types.operandTypes(binary);
    for (TypeRef operand : operands) {
      if (operand != null && operand.errable()) {
        diagnostics.error(
            location,
            "Operand of '"
                + keyword
                + "' is errable ('"
                + describe(operand)
                + "'): handle the error first, for example with ?default(...)");
        return;
      }
    }
    TypeRef left = operands[0];
    TypeRef right = operands[1];
    if ((binary.operator().equals("==") || binary.operator().equals("same"))
        && ((left != null && left.vajramType() != null)
            || (right != null && right.vajramType() != null))) {
      diagnostics.error(location, "Function values cannot be compared with '" + keyword + "'");
      return;
    }
    if (left == null || right == null) {
      return; // not known to Keka: the target compiler checks it
    }
    if (binary.operator().equals("+")
        && (ExprTypes.isNamed(left, "string") || ExprTypes.isNamed(right, "string"))) {
      return; // joining text: the other operand is written as text
    }
    if ((binary.operator().equals("==") || binary.operator().equals("same"))
        && !left.errable()
        && !right.errable()
        && (table.convertsToUnion(left.name(), right.name())
            || table.convertsToUnion(right.name(), left.name()))) {
      return; // a variant compared with its union
    }
    if (!ExprTypes.sameType(left, right)) {
      diagnostics.error(
          location,
          "'"
              + keyword
              + "' needs two operands of the same type, but got '"
              + describe(left)
              + "' and '"
              + describe(right)
              + "': there are no implicit conversions");
      return;
    }
    String requirement = requirement(binary.operator(), left);
    if (requirement != null) {
      diagnostics.error(
          location, "'" + keyword + "' " + requirement + ", not '" + describe(left) + "'");
      return;
    }
    boolean overflows =
        ExprTypes.isInteger(left)
            && (binary.operator().equals("+")
                || binary.operator().equals("-")
                || binary.operator().equals("*"));
    if (overflows && !insideLambdas.contains(binary)) {
      if (site == Site.RESOLVER) {
        diagnostics.error(
            location,
            "Integer '"
                + keyword
                + "' can overflow, which fails the element: compute it in a field or the output"
                + " block rather than in a resolver");
      } else if (!table.isErrable(file)) {
        diagnostics.error(
            location,
            "Integer '"
                + keyword
                + "' can overflow, which fails the element, so vajram '"
                + file.vajram().name()
                + "' must be errable: declare ': "
                + file.vajram().outputType().name()
                + "?' or make it soon");
      }
    }
  }

  /** What an operator needs from its operand type, or null when the type is fine. */
  private static @Nullable String requirement(String operator, TypeRef type) {
    return switch (operator) {
      case "+" ->
          ExprTypes.isNumeric(type) || ExprTypes.isNamed(type, "string")
              ? null
              : "needs numbers or strings";
      case "-", "*", "/", "%" -> ExprTypes.isNumeric(type) ? null : "needs numbers";
      case "<", "<=", ">", ">=" ->
          ExprTypes.isNumeric(type) || ExprTypes.isNamed(type, "string")
              ? null
              : "compares numbers or strings";
      case "&&", "||" -> ExprTypes.isNamed(type, "bool") ? null : "needs bools";
      default -> null; // eq, same: any two values of one type
    };
  }

  private static boolean isOperator(String operator) {
    return switch (operator) {
      case "+", "-", "*", "/", "%", "<", "<=", ">", ">=", "==", "same", "&&", "||" -> true;
      default -> false;
    };
  }

  static String keyword(String operator) {
    return switch (operator) {
      case "-" -> "sub";
      case "*" -> "mul";
      case "/" -> "div";
      case "%" -> "rem";
      case "<" -> "lt";
      case "<=" -> "le";
      case ">" -> "gt";
      case ">=" -> "ge";
      case "==" -> "eq";
      case "&&" -> "and";
      case "||" -> "or";
      default -> operator;
    };
  }

  /** A type as written: {@code List<string>}, {@code User?}, {@code *vj (n: int32): int32}. */
  static String describe(TypeRef type) {
    if (type.vajramType() != null) {
      StringBuilder sb = new StringBuilder(type.mutable() ? "*vj (" : "vj (");
      var inputs = type.vajramType().inputs();
      for (int i = 0; i < inputs.size(); i++) {
        sb.append(i == 0 ? "" : ", ")
            .append(inputs.get(i).name())
            .append(": ")
            .append(describe(inputs.get(i).type()));
      }
      return sb.append("): ").append(describe(type.vajramType().output())).toString();
    }
    StringBuilder sb = new StringBuilder(type.name());
    if (!type.typeArgs().isEmpty()) {
      sb.append('<');
      for (int i = 0; i < type.typeArgs().size(); i++) {
        sb.append(i == 0 ? "" : ", ").append(describe(type.typeArgs().get(i)));
      }
      sb.append('>');
    }
    return type.errable() ? sb.append('?').toString() : sb.toString();
  }
}
