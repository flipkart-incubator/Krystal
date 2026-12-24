package com.flipkart.krystal.keka.rust.resolve;

import com.flipkart.krystal.keka.rust.ast.Callers;
import com.flipkart.krystal.keka.rust.ast.InputDecl;
import com.flipkart.krystal.keka.rust.ast.ModelDef;
import com.flipkart.krystal.keka.rust.ast.ModelFile;
import com.flipkart.krystal.keka.rust.ast.VajramDef;
import com.flipkart.krystal.keka.rust.diag.Diagnostics;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Checks a model's body and its {@code impl} clause (see "Model methods", "End of life" and "Models
 * implementing models" in the language spec):
 *
 * <ul>
 *   <li>Method names are unique; only an object model has ending vajrams, and at most one default
 *       end.
 *   <li>A model that implements another has its kind and {@code `explicitEnd}, repeats its fields,
 *       provides every method it declares without a body, and is allowed by its {@code impl:}
 *       permission.
 * </ul>
 */
final class MethodValidator {

  private final SymbolTable table;
  private final Diagnostics diagnostics;

  private MethodValidator(SymbolTable table, Diagnostics diagnostics) {
    this.table = table;
    this.diagnostics = diagnostics;
  }

  static void validate(SymbolTable table, Diagnostics diagnostics) {
    MethodValidator validator = new MethodValidator(table, diagnostics);
    for (ModelFile file : table.models()) {
      validator.validateMethods(file.model());
      if (file.model().implOf() != null) {
        validator.validateImpl(file);
      }
    }
  }

  private void validateMethods(ModelDef model) {
    Set<String> names = new HashSet<>();
    int defaultEnds = 0;
    for (ModelDef.Method method : model.methods()) {
      VajramDef vajram = method.vajram();
      if (method.kind() == ModelDef.Method.Kind.DEFAULT_END) {
        if (++defaultEnds == 2) {
          diagnostics.error(
              vajram.location(), "Model '" + model.name() + "' declares more than one default end");
        }
      } else if (!names.add(method.name())) {
        diagnostics.error(
            vajram.location(),
            "Model '" + model.name() + "' declares method '" + method.name() + "' twice");
      }
      if (method.kind() != ModelDef.Method.Kind.METHOD && !model.isObject()) {
        diagnostics.error(
            vajram.location(),
            "Value model '"
                + model.name()
                + "' cannot have "
                + (method.kind() == ModelDef.Method.Kind.ENDING
                    ? "ending vajram '" + method.name() + "'"
                    : "a default end")
                + ": only an object model's values are ended");
      }
    }
  }

  private void validateImpl(ModelFile file) {
    ModelDef model = file.model();
    String parentName = Objects.requireNonNull(model.implOf());
    ModelFile parentFile = table.modelFile(parentName);
    if (parentFile == null) {
      diagnostics.error(
          model.location(),
          "Model '" + model.name() + "' implements '" + parentName + "', which is not a model");
      return;
    }
    if (implementsItself(model)) {
      diagnostics.error(
          model.location(),
          "Model '" + model.name() + "' implements itself, through '" + parentName + "'");
      return;
    }
    ModelDef parent = parentFile.model();
    if (parent.isUnion()) {
      diagnostics.error(
          model.location(),
          "Model '"
              + model.name()
              + "' cannot implement union '"
              + parentName
              + "': list it as a variant instead");
      return;
    }
    if (parent.isObject() != model.isObject()
        || parent.isExplicitEndMust() != model.isExplicitEndMust()) {
      diagnostics.error(
          model.location(),
          "Model '"
              + model.name()
              + "' implements '"
              + parentName
              + "', so it has its kind: declare it "
              + (parent.isObject() ? "`obj" : "`val")
              + (parent.isExplicitEndMust() ? " `explicitEnd(Must)" : "")
              + " too");
    }
    for (ModelDef.FieldDecl field : parent.fields()) {
      ModelDef.FieldDecl own =
          model.fields().stream()
              .filter(candidate -> candidate.name().equals(field.name()))
              .findFirst()
              .orElse(null);
      if (own == null || !own.type().equals(field.type())) {
        diagnostics.error(
            model.location(),
            "Model '"
                + model.name()
                + "' implements '"
                + parentName
                + "', so it repeats its field '"
                + field.name()
                + ": "
                + field.type().name()
                + "'");
      }
    }
    for (ModelDef.Method method : parent.methods()) {
      if (method.kind() != ModelDef.Method.Kind.METHOD || method.hasBody()) {
        continue;
      }
      ModelDef.Method provided = model.method(method.name());
      if (provided == null || !provided.hasBody()) {
        diagnostics.error(
            model.location(),
            "Model '"
                + model.name()
                + "' implements '"
                + parentName
                + "', so it must provide method '"
                + method.name()
                + "'");
      } else if (!sameSignature(method, provided)) {
        diagnostics.error(
            provided.vajram().location(),
            "Method '"
                + method.name()
                + "' of '"
                + model.name()
                + "' must have the signature it has in '"
                + parentName
                + "': the same inputs, output and '*' marker");
      }
    }
    checkImplPermission(file, parentFile);
  }

  private boolean implementsItself(ModelDef model) {
    Set<String> seen = new HashSet<>();
    String current = model.name();
    while (current != null && seen.add(current)) {
      ModelDef next = table.model(current);
      current = next == null ? null : next.implOf();
      if (model.name().equals(current)) {
        return true;
      }
    }
    return false;
  }

  private static boolean sameSignature(ModelDef.Method declared, ModelDef.Method provided) {
    VajramDef a = declared.vajram();
    VajramDef b = provided.vajram();
    return declared.mutableThis() == provided.mutableThis()
        && a.outputType().equals(b.outputType())
        && inputs(a.inputs()).equals(inputs(b.inputs()));
  }

  private static List<String> inputs(List<InputDecl> inputs) {
    return inputs.stream().map(input -> input.name() + ":" + input.type()).toList();
  }

  /**
   * Only the direct parent's {@code impl:} permission is checked. Without one, a model may be
   * implemented in its compilation unit ({@code module}), as a vajram may be called.
   */
  private void checkImplPermission(ModelFile file, ModelFile parentFile) {
    ModelDef model = file.model();
    ModelDef parent = parentFile.model();
    ModelDef.@Nullable ImplPermission permission = parent.implPermission();
    String level = permission == null ? Callers.Level.MODULE : permission.level();
    boolean allowed;
    String allowedText;
    if (level == null) {
      allowed = Objects.requireNonNull(permission).names().contains(model.name());
      allowedText = "only " + permission.names();
    } else {
      allowed =
          switch (level) {
            case Callers.Level.PRIVATE -> file.sourcePath().equals(parentFile.sourcePath());
            case Callers.Level.PACKAGE ->
                file.packageSegments().equals(parentFile.packageSegments());
            default -> true; // module and public: one compilation unit is compiled at a time
          };
      allowedText = "impl:" + level;
    }
    if (!allowed) {
      diagnostics.error(
          model.location(),
          "Model '"
              + model.name()
              + "' cannot implement '"
              + parent.name()
              + "': its permission allows "
              + allowedText);
    }
  }
}
