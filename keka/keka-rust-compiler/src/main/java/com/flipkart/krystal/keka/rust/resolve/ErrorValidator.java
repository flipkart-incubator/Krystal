package com.flipkart.krystal.keka.rust.resolve;

import com.flipkart.krystal.keka.rust.ast.ComputedFacet;
import com.flipkart.krystal.keka.rust.ast.Dependency;
import com.flipkart.krystal.keka.rust.ast.Expr;
import com.flipkart.krystal.keka.rust.ast.Field;
import com.flipkart.krystal.keka.rust.ast.LogicBlock;
import com.flipkart.krystal.keka.rust.ast.ModelDef;
import com.flipkart.krystal.keka.rust.ast.OutputBlock;
import com.flipkart.krystal.keka.rust.ast.SourceLocation;
import com.flipkart.krystal.keka.rust.ast.Statement;
import com.flipkart.krystal.keka.rust.ast.TypeRef;
import com.flipkart.krystal.keka.rust.ast.VajramFile;
import com.flipkart.krystal.keka.rust.diag.Diagnostics;
import java.util.List;
import java.util.function.Consumer;

/**
 * Checks errors (see "Errors" in the language spec): an {@code err} statement fails with a value of
 * an error model, one declared with {@code err}. {@code err "message";} is a compile error.
 */
final class ErrorValidator {

  private final SymbolTable table;
  private final Diagnostics diagnostics;
  private final ExprTypes types;

  private ErrorValidator(VajramFile file, SymbolTable table, Diagnostics diagnostics) {
    this.table = table;
    this.diagnostics = diagnostics;
    this.types = new ExprTypes(table, file);
  }

  static void validate(List<VajramFile> files, SymbolTable table, Diagnostics diagnostics) {
    for (VajramFile file : files) {
      new ErrorValidator(file, table, diagnostics).validate(file);
    }
  }

  private void validate(VajramFile file) {
    for (ComputedFacet facet : file.vajram().computedFacets()) {
      if (facet instanceof Field field) {
        forEachThrow(field.value(), thrown -> check(thrown, field.location()));
      } else if (facet instanceof Dependency dependency) {
        ExprWalker.walk(
            dependency.invocation(),
            expr -> forEachThrowIn(expr, thrown -> check(thrown, dependency.location())));
      }
    }
    SourceLocation location = file.vajram().location();
    if (file.vajram().outputBlock() instanceof OutputBlock.Logic logic) {
      ExprWalker.walkStatements(
          logic.body(),
          statement -> {
            if (statement instanceof Statement.Fail thrown) {
              check(thrown, location);
            }
          });
    }
  }

  private static void forEachThrow(Expr expr, Consumer<Statement.Fail> visitor) {
    ExprWalker.walk(expr, nested -> forEachThrowIn(nested, visitor));
  }

  /** The throws written directly in the blocks of {@code expr}, if it is an {@code if}. */
  private static void forEachThrowIn(Expr expr, Consumer<Statement.Fail> visitor) {
    if (!(expr instanceof Expr.If conditional)) {
      return;
    }
    conditional.arms().forEach(arm -> throwsOf(arm.block(), visitor));
    if (conditional.elseBlock() != null) {
      throwsOf(conditional.elseBlock(), visitor);
    }
  }

  private static void throwsOf(LogicBlock block, Consumer<Statement.Fail> visitor) {
    for (Statement statement : block.statements()) {
      if (statement instanceof Statement.Fail thrown) {
        visitor.accept(thrown);
      }
    }
  }

  private void check(Statement.Fail thrown, SourceLocation location) {
    TypeRef type = types.typeOf(thrown.value());
    if (type == null) {
      return; // not known to Keka: the target compiler checks it
    }
    if (type.name().equals(ExprTypes.ANY_ERROR)) {
      return; // an error caught by a catch-all, raised again
    }
    ModelDef model = type.errable() ? null : table.model(type.name());
    if (model == null || !model.isError()) {
      diagnostics.error(
          location,
          "'err' fails with an error model, declared with 'err' (for example 'err OutOfRange(value:"
              + " int64)', then 'err new OutOfRange(value = x);'), not '"
              + type.name()
              + (type.errable() ? "?" : "")
              + "'");
    }
  }
}
