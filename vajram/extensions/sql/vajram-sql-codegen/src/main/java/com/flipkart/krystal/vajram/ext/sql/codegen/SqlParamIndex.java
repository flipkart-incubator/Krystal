package com.flipkart.krystal.vajram.ext.sql.codegen;

import com.palantir.javapoet.CodeBlock;
import java.util.ArrayList;
import java.util.List;

/**
 * Tracks the index of the next SQL parameter while the SQL of a query is being generated.
 *
 * <p>The index is a constant as long as every preceding condition has a fixed number of parameters.
 * After a condition whose number of parameters is known only at run time (see {@link
 * WhereOperator#hasDynamicParamCount()}), the index becomes a java expression which adds that
 * number at run time.
 */
public final class SqlParamIndex {

  private final SqlDriverConfig sqlDriverConfig;

  /** Number of preceding parameters which are always present. */
  private int fixedCount;

  /** Java expressions computing the number of parameters of the preceding dynamic conditions. */
  private final List<CodeBlock> dynamicCounts = new ArrayList<>();

  SqlParamIndex(SqlDriverConfig sqlDriverConfig) {
    this.sqlDriverConfig = sqlDriverConfig;
  }

  /**
   * Returns a java expression for the placeholder of the parameter which is {@code offset}
   * parameters after the next one. Does not move the index.
   */
  CodeBlock placeholder(int offset) {
    int fixedIndex = fixedCount + 1 + offset;
    if (dynamicCounts.isEmpty()) {
      return CodeBlock.of("$S", sqlDriverConfig.getParamPlaceholder(fixedIndex));
    }
    return sqlDriverConfig.getParamPlaceholder(
        CodeBlock.of("($L + $L)", fixedIndex, CodeBlock.join(dynamicCounts, " + ")));
  }

  /** Moves the index past {@code count} parameters. */
  void advance(int count) {
    fixedCount += count;
  }

  /** Moves the index past as many parameters as the given {@code int} java expression computes. */
  void advance(CodeBlock count) {
    dynamicCounts.add(count);
  }
}
