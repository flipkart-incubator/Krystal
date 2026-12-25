package com.flipkart.krystal.vajram.ext.sql.vertx.samples.users.clause;

import com.flipkart.krystal.model.ModelRoot;
import com.flipkart.krystal.model.PlainJavaObject;
import com.flipkart.krystal.model.SupportedModelProtocol;
import com.flipkart.krystal.vajram.ext.sql.lang.ColumnPredicate;
import com.flipkart.krystal.vajram.ext.sql.lang.WHERE;
import com.flipkart.krystal.vajram.ext.sql.lang.operators.comparison.IsInRange;
import com.flipkart.krystal.vajram.ext.sql.model.Column;
import com.flipkart.krystal.vajram.ext.sql.vertx.samples.users.model.Order;
import com.google.common.collect.Range;

/**
 * WHERE predicate with two {@code @IsInRange} filters. Each range may have both bounds, only one of
 * them, or none.
 */
@ModelRoot
@SupportedModelProtocol(PlainJavaObject.class)
@WHERE(inTable = Order.class)
public interface OrderTimeAndAmountInRange extends ColumnPredicate {

  @Column("orderTime")
  @IsInRange
  Range<Long> orderTimeRange();

  @Column("amountCents")
  @IsInRange
  Range<Long> amountRange();

  static OrderTimeAndAmountInRange_ImmutPojo.Builder _builder() {
    return OrderTimeAndAmountInRange_ImmutPojo._builder();
  }
}
