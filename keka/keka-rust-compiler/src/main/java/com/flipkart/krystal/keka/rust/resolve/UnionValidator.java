package com.flipkart.krystal.keka.rust.resolve;

import com.flipkart.krystal.keka.rust.ast.ModelDef;
import com.flipkart.krystal.keka.rust.ast.ModelFile;
import com.flipkart.krystal.keka.rust.diag.Diagnostics;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks tagged union declarations (see "Tagged unions" in the language spec): the {@code `union}
 * annotation goes with a braced body of variants, every bare name is a known model, a union does
 * not contain itself, and no model is a variant twice (directly, or through a union listed inside),
 * so that every value has exactly one variant and every variant one short name.
 */
final class UnionValidator {

  private UnionValidator() {}

  static void validate(SymbolTable table, Diagnostics diagnostics) {
    for (ModelFile file : table.models()) {
      ModelDef model = file.model();
      if (model.hasUnionAnnotation() && !model.isUnion()) {
        diagnostics.error(
            model.location(),
            "Model '"
                + model.name()
                + "' is `union, so it lists its variants in braces: model "
                + model.name()
                + " { A; B(field: T); }");
      } else if (model.isUnion() && !model.hasUnionAnnotation()) {
        diagnostics.error(
            model.location(),
            "Model '" + model.name() + "' lists variants in braces, so it must be declared `union");
      }
      if (model.isUnion()) {
        validateUnion(model, table, diagnostics);
      }
    }
  }

  private static void validateUnion(ModelDef union, SymbolTable table, Diagnostics diagnostics) {
    if (union.variants().isEmpty()) {
      diagnostics.error(union.location(), "Union '" + union.name() + "' has no variants");
      return;
    }
    Set<String> listed = new HashSet<>();
    for (ModelDef.Variant variant : union.variants()) {
      if (!listed.add(variant.name())) {
        diagnostics.error(
            variant.location(),
            "Union '" + union.name() + "' lists '" + variant.name() + "' more than once");
        continue;
      }
      if (variant.isInline()) {
        continue;
      }
      ModelDef model = table.model(variant.name());
      if (model == null) {
        diagnostics.error(
            variant.location(),
            "Unknown model '"
                + variant.name()
                + "' in union '"
                + union.name()
                + "' (to declare a new variant without fields, write '"
                + variant.name()
                + "()')");
      } else if (model.isUnion() && containsUnion(model, union.name(), table, new HashSet<>())) {
        diagnostics.error(
            variant.location(),
            "Union '" + union.name() + "' contains itself through '" + variant.name() + "'");
        return;
      } else if (model.name().equals(union.name())) {
        diagnostics.error(
            variant.location(), "Union '" + union.name() + "' cannot list itself as a variant");
        return;
      }
    }
    checkOverlaps(union, table, diagnostics);
  }

  /** Whether {@code union} lists {@code target}, directly or through unions listed inside it. */
  private static boolean containsUnion(
      ModelDef union, String target, SymbolTable table, Set<String> visiting) {
    if (union.name().equals(target)) {
      return true;
    }
    if (!visiting.add(union.name())) {
      return false;
    }
    for (ModelDef.Variant variant : union.variants()) {
      ModelDef model = variant.isInline() ? null : table.model(variant.name());
      if (model != null && model.isUnion() && containsUnion(model, target, table, visiting)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Every concrete variant, reached through each entry of the union, must be reached once; and two
   * variants cannot share the short name an {@code is} arm uses.
   */
  private static void checkOverlaps(ModelDef union, SymbolTable table, Diagnostics diagnostics) {
    Map<String, String> reachedThrough = new HashMap<>();
    Map<String, String> byShortName = new HashMap<>();
    for (ModelDef.Variant variant : union.variants()) {
      String entry =
          variant.isInline()
              ? ModelDef.inlineVariantName(union.name(), variant.name())
              : variant.name();
      ModelDef model = table.model(entry);
      if (model == null) {
        continue;
      }
      List<String> concrete = model.isUnion() ? table.variantsOf(model) : List.of(entry);
      for (String name : concrete) {
        String previous = reachedThrough.putIfAbsent(name, variant.name());
        if (previous != null) {
          diagnostics.error(
              variant.location(),
              "Model '"
                  + name
                  + "' is a variant of union '"
                  + union.name()
                  + "' more than once (through '"
                  + previous
                  + "' and '"
                  + variant.name()
                  + "')");
          continue;
        }
        String shortName = ModelDef.shortName(name);
        String clash = byShortName.putIfAbsent(shortName, name);
        if (clash != null) {
          diagnostics.error(
              variant.location(),
              "Variants '"
                  + clash
                  + "' and '"
                  + name
                  + "' of union '"
                  + union.name()
                  + "' share the name '"
                  + shortName
                  + "', so an 'is' arm could not tell them apart");
        }
      }
    }
  }

  /** The models a union directly contains, for the containment-cycle check. */
  static List<String> directVariantModels(ModelDef union) {
    List<String> out = new ArrayList<>();
    for (ModelDef.Variant variant : union.variants()) {
      out.add(
          variant.isInline()
              ? ModelDef.inlineVariantName(union.name(), variant.name())
              : variant.name());
    }
    return out;
  }
}
