package com.flipkart.krystal.vajram.ext.sql.vertx.samples.users.statement;

import static com.flipkart.krystal.annos.ComputeDelegationMode.SYNC;
import static com.flipkart.krystal.model.IfAbsent.IfAbsentThen.FAIL;
import static com.flipkart.krystal.vajram.ext.sql.lang.ORDER.Direction.ASC;

import com.flipkart.krystal.annos.CallGraphDelegationMode;
import com.flipkart.krystal.model.IfAbsent;
import com.flipkart.krystal.vajram.Trait;
import com.flipkart.krystal.vajram.TraitDef;
import com.flipkart.krystal.vajram.ext.sql.lang.LIMIT;
import com.flipkart.krystal.vajram.ext.sql.lang.ORDER;
import com.flipkart.krystal.vajram.ext.sql.lang.SELECT;
import com.flipkart.krystal.vajram.ext.sql.lang.SQL;
import com.flipkart.krystal.vajram.ext.sql.lang.SqlDialect;
import com.flipkart.krystal.vajram.ext.sql.vertx.samples.users.clause.OrderInfo;
import com.flipkart.krystal.vajram.ext.sql.vertx.samples.users.clause.OrderTimeIsInRange;
import com.flipkart.krystal.vajram.ext.sql.vertx.samples.users.clause.OrderUserOrAmountPredicate;
import java.util.List;

/**
 * Fetches orders which belong to a user or exceed an amount, and whose {@code orderTime} is within
 * a range. Demonstrates combining an OR predicate with another filter: the range applies to all the
 * branches of the OR.
 */
@SQL(dialect = SqlDialect.POSTGRESQL_18)
@SELECT
@Trait
@CallGraphDelegationMode(SYNC)
public interface GetOrdersByUserOrAmountInTimeRange
    extends TraitDef<
        @ORDER(by = "orderId", direction = ASC) @LIMIT(LIMIT.NO_LIMIT) List<OrderInfo>> {
  interface _Inputs {
    @IfAbsent(FAIL)
    OrderUserOrAmountPredicate where();

    @IfAbsent(FAIL)
    OrderTimeIsInRange and();
  }
}
