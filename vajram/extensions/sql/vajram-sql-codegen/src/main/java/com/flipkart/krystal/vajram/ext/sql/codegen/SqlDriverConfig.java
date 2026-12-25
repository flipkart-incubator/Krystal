package com.flipkart.krystal.vajram.ext.sql.codegen;

import com.palantir.javapoet.CodeBlock;

/** Describes how a SQL driver refers to the parameters of a prepared statement. */
public interface SqlDriverConfig {

  /**
   * Returns the SQL text of the placeholder of a parameter.
   *
   * @param paramIndex the 1-based index of the parameter
   */
  String getParamPlaceholder(int paramIndex);

  /**
   * Returns a java expression which computes the SQL text of the placeholder of a parameter whose
   * index is known only at run time.
   *
   * @param paramIndex an {@code int} java expression which computes the 1-based index of the
   *     parameter. It is safe to use as an operand of a string concatenation.
   */
  CodeBlock getParamPlaceholder(CodeBlock paramIndex);
}
