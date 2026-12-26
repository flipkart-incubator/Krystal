package com.flipkart.krystal.vajram.ext.sql.codegen;

import com.flipkart.krystal.vajram.ext.sql.codegen.SqlQueryModel.WhereColumn;
import com.flipkart.krystal.vajram.ext.sql.codegen.SqlQueryModel.WhereLeaf;
import com.palantir.javapoet.CodeBlock;

/** Compares a column with a single value, for example {@code id = $1}. */
record SimpleWhereOperator(String operator) implements WhereOperator {

  @Override
  public CodeBlock toSql(
      String columnRef, WhereLeaf leaf, WhereColumn col, SqlParamIndex paramIndex) {
    CodeBlock sql =
        CodeBlock.of("$S + $L", columnRef + " " + operator + " ", paramIndex.placeholder(0));
    paramIndex.advance(1);
    return sql;
  }

  @Override
  public CodeBlock getJavaParamAccessor(WhereLeaf leaf, WhereColumn col) {
    return CodeBlock.of("$L.$L()", leaf.javaAccessorPrefix(), col.accessorMethod());
  }

  @Override
  public boolean hasDynamicParamCount() {
    return false;
  }
}
