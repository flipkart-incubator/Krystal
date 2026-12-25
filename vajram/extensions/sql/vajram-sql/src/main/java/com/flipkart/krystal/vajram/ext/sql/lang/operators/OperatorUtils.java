package com.flipkart.krystal.vajram.ext.sql.lang.operators;

import com.google.common.collect.Range;
import java.util.ArrayList;
import java.util.List;
import lombok.experimental.UtilityClass;

@UtilityClass
public class OperatorUtils {

  /**
   * Returns the SQL which checks that a column is in the given range. A missing bound is left out,
   * and does not use up a placeholder: if the range has only an upper bound, then the upper bound
   * uses the first placeholder.
   *
   * @param firstPlaceholder placeholder of the first value in {@link #rangeSqlParams}
   * @param secondPlaceholder placeholder of the second value in {@link #rangeSqlParams}
   */
  public static String rangeComparisonSql(
      String column, Range<?> range, String firstPlaceholder, String secondPlaceholder) {
    if (!range.hasLowerBound() && !range.hasUpperBound()) {
      // Unbounded range means always true - so just return TRUE so that it fits nicely in the
      // surrounding WHERE clause
      return "TRUE";
    }
    List<String> bounds = new ArrayList<>();
    if (range.hasLowerBound()) {
      bounds.add(column + " " + lowerBoundOperator(range) + " " + firstPlaceholder);
    }
    if (range.hasUpperBound()) {
      String placeholder = range.hasLowerBound() ? secondPlaceholder : firstPlaceholder;
      bounds.add(column + " " + upperBoundOperator(range) + " " + placeholder);
    }
    return String.join(" AND ", bounds);
  }

  /** Returns the number of bounds which the range has. This is the size of its SQL params. */
  public static int rangeSqlParamCount(Range<?> range) {
    return (range.hasLowerBound() ? 1 : 0) + (range.hasUpperBound() ? 1 : 0);
  }

  /** Returns the bounds which the range has: the lower bound first, and then the upper bound. */
  public static List<Object> rangeSqlParams(Range<?> range) {
    List<Object> params = new ArrayList<>(2);
    if (range.hasLowerBound()) {
      params.add(range.lowerEndpoint());
    }
    if (range.hasUpperBound()) {
      params.add(range.upperEndpoint());
    }
    return params;
  }

  public static String lowerBoundOperator(Range<?> range) {
    return switch (range.lowerBoundType()) {
      case OPEN -> ">";
      case CLOSED -> ">=";
    };
  }

  public static String upperBoundOperator(Range<?> range) {
    return switch (range.upperBoundType()) {
      case OPEN -> "<";
      case CLOSED -> "<=";
    };
  }
}
