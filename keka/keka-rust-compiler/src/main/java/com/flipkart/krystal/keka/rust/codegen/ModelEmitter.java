package com.flipkart.krystal.keka.rust.codegen;

import com.flipkart.krystal.keka.rust.ast.Expr;
import com.flipkart.krystal.keka.rust.ast.ModelDef;
import com.flipkart.krystal.keka.rust.ast.ModelFile;
import com.flipkart.krystal.keka.rust.ast.TypeRef;
import com.flipkart.krystal.keka.rust.resolve.ModelTraits;
import com.flipkart.krystal.keka.rust.resolve.SymbolTable;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Emits Rust for models. A value model derives its comparison traits, which back {@code eq}, and
 * every model implements the prelude's {@code Same} trait, which backs {@code same}: field by field
 * for a value, by identity for an object. Field names keep their Keka spelling (with {@code
 * non_snake_case} allowed), so a member access in Keka is a plain transliteration.
 */
final class ModelEmitter {

  private ModelEmitter() {}

  static void emitModel(RustWriter w, ModelDef model, SymbolTable table) {
    if (model.isUnion()) {
      emitUnion(w, model, table);
      return;
    }
    // An object has identity: it is never copied, and is the same only as itself.
    List<String> derives =
        new ArrayList<>(model.isObject() ? List.of("Debug") : List.of("Debug", "Clone"));
    if (!model.isObject()) {
      derives.add("PartialEq");
      if (ModelTraits.isEq(table, model)) {
        derives.add("Eq");
      }
      if (ModelTraits.isHash(table, model)) {
        derives.add("Hash");
      }
    }
    w.line("#[derive(" + String.join(", ", derives) + ")]");
    w.line("#[allow(non_snake_case)]");
    if (table.isInlineVariant(model.name())) {
      w.line("#[allow(non_camel_case_types)]");
    }
    w.openBlock("pub struct " + Naming.rustModelName(model.name()));
    for (ModelDef.FieldDecl field : model.fields()) {
      w.line("pub " + field.name() + ": " + TypeMapper.toRustValueType(field.type()) + ",");
    }
    w.closeBlock();
    emitStructSame(w, model);
    emitErrModel(w, model);
    w.blank();
  }

  /** An error model can be thrown: it is wrapped in a {@code VajramError}. */
  private static void emitErrModel(RustWriter w, ModelDef model) {
    if (model.isError()) {
      w.line("impl crate::keka_rt::ErrModel for " + Naming.rustModelName(model.name()) + " {}");
    }
  }

  /** {@code same} for a struct: every field {@code same} for a value, identity for an object. */
  private static void emitStructSame(RustWriter w, ModelDef model) {
    String name = Naming.rustModelName(model.name());
    w.openBlock("impl crate::keka_rt::Same for " + name);
    if (model.isObject()) {
      w.line("fn same(&self, other: &Self) -> bool { std::ptr::eq(self, other) }");
    } else if (model.fields().isEmpty()) {
      w.line("fn same(&self, _other: &Self) -> bool { true }");
    } else {
      w.openBlock("fn same(&self, other: &Self) -> bool");
      w.line(
          model.fields().stream()
              .map(
                  field ->
                      "crate::keka_rt::Same::same(&self."
                          + field.name()
                          + ", &other."
                          + field.name()
                          + ")")
              .collect(Collectors.joining(" && ")));
      w.closeBlock();
    }
    w.closeBlock();
  }

  /**
   * {@code same} for a union: the same variant with {@code same} values, or identity for an object.
   */
  private static void emitUnionSame(RustWriter w, ModelDef union, List<String> variants) {
    String name = Naming.rustModelName(union.name());
    w.openBlock("impl crate::keka_rt::Same for " + name);
    if (union.isObject()) {
      w.line("fn same(&self, other: &Self) -> bool { std::ptr::eq(self, other) }");
      w.closeBlock();
      return;
    }
    w.line("#[allow(unreachable_patterns)]");
    w.openBlock("fn same(&self, other: &Self) -> bool");
    w.openBlock("match (self, other)");
    for (String variant : variants) {
      String rust = Naming.rustModelName(variant);
      w.line(
          "("
              + name
              + "::"
              + rust
              + "(a), "
              + name
              + "::"
              + rust
              + "(b)) => crate::keka_rt::Same::same(a, b),");
    }
    w.line("_ => false,");
    w.closeBlock();
    w.closeBlock();
    w.closeBlock();
  }

  /**
   * A union is a Rust enum with one variant per concrete variant (unions listed inside are
   * flattened), each holding that model's value. The models declared inside the union are emitted
   * first, as structs named {@code Union_Variant}. {@code From} conversions let a variant, or a
   * union whose variants are all variants of this one, be used where this union is expected.
   */
  private static void emitUnion(RustWriter w, ModelDef union, SymbolTable table) {
    for (ModelDef.Variant variant : union.variants()) {
      if (variant.isInline()) {
        ModelDef inline = table.model(ModelDef.inlineVariantName(union.name(), variant.name()));
        if (inline != null) {
          emitModel(w, inline, table);
        }
      }
    }
    String name = Naming.rustModelName(union.name());
    List<String> derives =
        new ArrayList<>(union.isObject() ? List.of("Debug") : List.of("Debug", "Clone"));
    if (!union.isObject()) {
      derives.add("PartialEq");
      if (ModelTraits.isEq(table, union)) {
        derives.add("Eq");
      }
      if (ModelTraits.isHash(table, union)) {
        derives.add("Hash");
      }
    }
    List<String> variants = table.variantsOf(union);
    w.line("#[derive(" + String.join(", ", derives) + ")]");
    w.line("#[allow(non_camel_case_types)]");
    w.openBlock("pub enum " + name);
    for (String variant : variants) {
      String rust = Naming.rustModelName(variant);
      w.line(rust + "(" + rust + "),");
    }
    w.closeBlock();
    emitUnionSame(w, union, variants);
    if (union.isError()) {
      // Failing with an error union's value fails with the variant it holds.
      w.openBlock("impl From<" + name + "> for crate::keka_rt::VajramError");
      w.openBlock("fn from(value: " + name + ") -> Self");
      w.openBlock("match value");
      for (String variant : variants) {
        w.line(
            name
                + "::"
                + Naming.rustModelName(variant)
                + "(v) => crate::keka_rt::VajramError::of(v),");
      }
      w.closeBlock();
      w.closeBlock();
      w.closeBlock();
    }
    for (String variant : variants) {
      String rust = Naming.rustModelName(variant);
      w.openBlock("impl From<" + rust + "> for " + name);
      w.line("fn from(value: " + rust + ") -> Self { " + name + "::" + rust + "(value) }");
      w.closeBlock();
    }
    for (ModelFile other : table.models()) {
      ModelDef smaller = other.model();
      if (!smaller.isUnion() || !table.convertsToUnion(smaller.name(), union.name())) {
        continue;
      }
      String from = Naming.rustModelName(smaller.name());
      w.openBlock("impl From<" + from + "> for " + name);
      w.openBlock("fn from(value: " + from + ") -> Self");
      w.openBlock("match value");
      for (String variant : table.variantsOf(smaller)) {
        String rust = Naming.rustModelName(variant);
        w.line(from + "::" + rust + "(v) => " + name + "::" + rust + "(v),");
      }
      w.closeBlock();
      w.closeBlock();
      w.closeBlock();
    }
    w.blank();
  }

  /** Rust for a constant default of a (non-errable) field type. */
  static String emitConstant(Expr expr, TypeRef type) {
    if (expr instanceof Expr.StringLiteral literal) {
      return literal.javaText() + ".to_string()";
    }
    if (expr instanceof Expr.IntLiteral literal) {
      return isFloat(type.name())
          ? "(" + literal.text() + " as " + TypeMapper.toRustValueType(type) + ")"
          : literal.text();
    }
    if (expr instanceof Expr.BoolLiteral literal) {
      return Boolean.toString(literal.value());
    }
    if (expr instanceof Expr.Array array) {
      TypeRef element = type.typeArgs().isEmpty() ? type : type.typeArgs().get(0);
      return "vec!["
          + array.elements().stream()
              .map(item -> emitConstant(item, element))
              .collect(Collectors.joining(", "))
          + "]";
    }
    if (expr instanceof Expr.BinaryOp binary) {
      String left = emitConstant(binary.left(), type);
      String right = emitConstant(binary.right(), type);
      if (binary.operator().equals("+") && type.name().equals("string")) {
        return "(" + left + " + &" + right + ")";
      }
      return "(" + left + " " + binary.operator() + " " + right + ")";
    }
    throw new IllegalStateException("Unhandled constant: " + expr.getClass());
  }

  private static boolean isFloat(String name) {
    return name.equals("float")
        || name.equals("float32")
        || name.equals("float64")
        || name.equals("double");
  }
}
