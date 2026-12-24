package com.flipkart.krystal.keka.rust.codegen;

import java.nio.file.Path;

/** camelCase (keka identifiers) &lt;-&gt; snake_case (Rust module/fn conventions). */
public final class Naming {

  private Naming() {}

  /**
   * A model's method {@code Model.op} is the vajram {@code model__op}; a {@code .} cannot be part
   * of a Rust name.
   */
  public static String toSnakeCase(String camel) {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < camel.length(); i++) {
      char c = camel.charAt(i);
      if (c == '.') {
        sb.append("__");
        continue;
      }
      if (Character.isUpperCase(c) && i > 0 && camel.charAt(i - 1) == '.') {
        sb.append(Character.toLowerCase(c));
      } else if (Character.isUpperCase(c)) {
        if (i > 0) {
          sb.append('_');
        }
        sb.append(Character.toLowerCase(c));
      } else {
        sb.append(c);
      }
    }
    return sb.toString();
  }

  /**
   * The Rust name of a model: its own name, or {@code Union_Variant} for a model declared inside a
   * union ({@code Union.Variant} in Keka).
   */
  public static String rustModelName(String modelName) {
    return modelName.replace('.', '_');
  }

  /** Also turns the {@code .} of a method's vajram name ({@code Model.op}) into {@code __}. */
  public static String capitalize(String s) {
    String name = s.replace(".", "__");
    return name.isEmpty() ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
  }

  public static String sourceModuleName(Path sourcePath) {
    String fileName = sourcePath.getFileName().toString();
    int extensionStart = fileName.lastIndexOf('.');
    return toSnakeCase(extensionStart == -1 ? fileName : fileName.substring(0, extensionStart));
  }
}
