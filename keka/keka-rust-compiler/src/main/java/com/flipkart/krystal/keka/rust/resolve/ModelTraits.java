package com.flipkart.krystal.keka.rust.resolve;

import com.flipkart.krystal.keka.rust.ast.ModelDef;
import com.flipkart.krystal.keka.rust.ast.TypeRef;
import java.util.HashSet;
import java.util.Set;

/**
 * Whether values of a type (a union: all of its variants) can be compared for equality ({@code Eq})
 * and hashed ({@code Hash}). Floats are neither; sets and maps can be compared but not hashed.
 */
public final class ModelTraits {

  private ModelTraits() {}

  public static boolean isEq(SymbolTable table, ModelDef model) {
    return isEq(table, TypeRef.simple(model.name()), new HashSet<>());
  }

  public static boolean isHash(SymbolTable table, ModelDef model) {
    return isHash(table, TypeRef.simple(model.name()), new HashSet<>());
  }

  public static boolean isEq(SymbolTable table, TypeRef type) {
    return isEq(table, type, new HashSet<>());
  }

  public static boolean isHash(SymbolTable table, TypeRef type) {
    return isHash(table, type, new HashSet<>());
  }

  private static boolean isEq(SymbolTable table, TypeRef type, Set<String> visiting) {
    String name = type.name();
    if (isFloat(name)) {
      return false;
    }
    ModelDef model = table.model(name);
    if (model != null) {
      if (!visiting.add(name)) {
        return true;
      }
      boolean result =
          model.isUnion()
              ? table.variantsOf(model).stream()
                  .allMatch(variant -> isEq(table, TypeRef.simple(variant), visiting))
              : model.fields().stream().allMatch(field -> isEq(table, field.type(), visiting));
      visiting.remove(name);
      return result;
    }
    return type.typeArgs().stream().allMatch(argument -> isEq(table, argument, visiting));
  }

  private static boolean isHash(SymbolTable table, TypeRef type, Set<String> visiting) {
    String name = type.name();
    if (isFloat(name) || name.equals("Set") || name.equals("Map")) {
      return false;
    }
    ModelDef model = table.model(name);
    if (model != null) {
      if (!visiting.add(name)) {
        return true;
      }
      boolean result =
          model.isUnion()
              ? table.variantsOf(model).stream()
                  .allMatch(variant -> isHash(table, TypeRef.simple(variant), visiting))
              : model.fields().stream().allMatch(field -> isHash(table, field.type(), visiting));
      visiting.remove(name);
      return result;
    }
    return type.typeArgs().stream().allMatch(argument -> isHash(table, argument, visiting));
  }

  private static boolean isFloat(String name) {
    return name.equals("float")
        || name.equals("float32")
        || name.equals("float64")
        || name.equals("double");
  }
}
