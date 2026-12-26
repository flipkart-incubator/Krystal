package com.flipkart.krystal.vajram.ext.sql.codegen;

import com.flipkart.krystal.vajram.ext.sql.codegen.SqlQueryModel.WhereColumn;
import com.flipkart.krystal.vajram.ext.sql.codegen.SqlQueryModel.WhereLeaf;
import com.flipkart.krystal.vajram.ext.sql.lang.operators.OperatorUtils;
import com.palantir.javapoet.CodeBlock;

/**
 * {@link WhereOperator} implementation for {@code @IsInRange} comparisons.
 *
 * <p>The bounds of a {@code Range<T>} are known only at run time, so the generated code delegates
 * to {@link OperatorUtils#rangeComparisonSql}, which chooses the SQL operators from the {@link
 * com.google.common.collect.BoundType} of each bound:
 *
 * <pre>{@code
 * col >= $1 AND col < $2          (closedOpen)
 * col > $1 AND col <= $2          (openClosed)
 * col >= $1 AND col <= $2         (closed)
 * col > $1 AND col < $2           (open)
 * col >= $1                       (atLeast)
 * col > $1                        (greaterThan)
 * col <= $1                       (atMost)
 * col < $1                        (lessThan)
 * TRUE                            (all)
 * }</pre>
 *
 * <p>A missing bound has neither a placeholder in the SQL nor a value in {@link
 * OperatorUtils#rangeSqlParams}. So the condition has zero, one or two parameters, and the
 * placeholders of all the conditions after it are numbered at run time, using {@link
 * OperatorUtils#rangeSqlParamCount}.
 */
record RangeWhereOperator() implements WhereOperator {

  @Override
  public CodeBlock toSql(
      String columnRef, WhereLeaf leaf, WhereColumn col, SqlParamIndex paramIndex) {
    CodeBlock range = getRangeAccessor(leaf, col);
    CodeBlock sql =
        CodeBlock.of(
            "$T.rangeComparisonSql($S, $L, $L, $L)",
            OperatorUtils.class,
            columnRef,
            range,
            paramIndex.placeholder(0),
            paramIndex.placeholder(1));
    paramIndex.advance(CodeBlock.of("$T.rangeSqlParamCount($L)", OperatorUtils.class, range));
    return sql;
  }

  @Override
  public CodeBlock getJavaParamAccessor(WhereLeaf leaf, WhereColumn col) {
    return CodeBlock.of("$T.rangeSqlParams($L)", OperatorUtils.class, getRangeAccessor(leaf, col));
  }

  @Override
  public boolean hasDynamicParamCount() {
    return true;
  }

  private static CodeBlock getRangeAccessor(WhereLeaf leaf, WhereColumn col) {
    return CodeBlock.of("$L.$L()", leaf.javaAccessorPrefix(), col.accessorMethod());
  }
}
