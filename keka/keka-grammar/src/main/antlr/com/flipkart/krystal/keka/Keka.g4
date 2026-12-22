grammar Keka;

@header {
package com.flipkart.krystal.keka;
}

program
    : keka_file
    ;

// Every declaration is written `name: Type`, with its annotations after the colon, so that names line up
// at the left (e.g. `` productId: `batched string ``).

keka_file: package_decl imports_decl* top_level_file_element+ ;

top_level_file_element: vajram_def | type_def | model_def;

// `vj name(inputs): Output`. `*vj` declares a vajram with an effect: it changes state outside its
// own scope. The body is its facets, then its output logic in a block of its own: `{{ x * 2 }}`
// when there are no facets.
vajram_def : annotation* MUTATION? VJ ID inputs_decl output_decl injection_decl? permissions? vajram_body ;

vajram_body : '{' (computed_facet)* output_logic '}' ;

type_def : annotation_def;

// A model: all data is a model. Every model declares its kind with an annotation: `val (a value
// model) or `obj (an object model, which has identity); an object model may also require its values
// to be ended explicitly: `explicitEnd(Must).
// Fields
// are separated by `;` (a trailing `;` is allowed), may carry annotations and a constant default,
// and may be errable (`T?`: a value, an error or nil). Then, in order: `impl Parent` (the model it
// implements), `permit <usage> impl:<level>`, and a body of methods in braces.
// A tagged union (`union) lists its variants in braces instead: `Card;` names an existing model, and
// `Cash(amount: int64);` or `Unknown();` declares a model inside the union. Its methods follow
// the variants.
// An error model is declared with `err` in place of `model` (`err NotFound(id: string)`, or
// `` `union err StatementError { NotFound; TooLate(); } ``): it is always a value model.
model_def: annotation* (MODEL | ERR) ID
    ( LPAREN model_field_list? RPAREN model_impl? permissions? (LCURLY model_member* RCURLY)?
    | permissions? LCURLY union_variant_list? model_member* RCURLY
    );

model_impl: IMPL ID;

// A method of a model: a vajram called on a value, `acc.currentBalance()`. `this` is implicit,
// an immutable borrow of the value; a method that mutates it marks its name with `*`, as it is
// called: `vj *deposit(amountMinor: int64)`, called `acc.*deposit(...)`. `*vj` (an external
// effect) and `*name` (mutates the value) are independent.
// A method without a body (`;`) must be provided by every implementation of the model.
// An ending vajram (`end commit(...)`, `*end` for an effect) takes the value over and ends it.
// The default end (`end { ... }`, `*end ~<E> { ... }`) has no name, no inputs and no output type:
// only the runtime calls it.
model_member: method_def | ending_def | default_end_def;

method_def: annotation* MUTATION? VJ MUTATION? ID inputs_decl output_decl injection_decl? permissions? (vajram_body | SEMI);

ending_def: annotation* MUTATION? END ID inputs_decl output_decl injection_decl? permissions? vajram_body;

default_end_def: annotation* MUTATION? END (completion_suffix err_domain?)? injection_decl? vajram_body;

union_variant_list: union_variant (SEMI union_variant)* SEMI?;

union_variant: ID (LPAREN model_field_list? RPAREN)?;

model_field_list: model_field (SEMI model_field)* SEMI?;

model_field: ID COLON annotation* nowType (ASSIGN annotation_value)?;

// A custom annotation definition, e.g. `` `target(kinds = [VAJRAM]) `type table(name: string, indexed: bool = false) ``.
// Its parameters are compile-time constants (see annotation_value); a trailing comma is allowed and
// an annotation with no parameters is a marker annotation, and its parentheses are optional.
annotation_def: annotation* BACKTICK TYPE ID (LPAREN annotation_def_field_list? RPAREN)?;

annotation_def_field_list : (annotation_field COMMA)* annotation_field COMMA? ;

package_decl: annotation* PACKAGE qualifiedName SEMI;

imports_decl: IMPORT (VJ | MODEL | TYPE | BACKTICK TYPE) ID FROM qualifiedName SEMI;

qualifiedName: ID ('.' ID)*;

// A facet: a named dependency or field, or an unnamed facet. An unnamed facet is a vajram call, an
// expression or an `err` statement followed by `;`, e.g. `save(row = row);`,
// `writer.println("ready: " + user.name);` or `if (age lt 0) { err new InvalidAge(); };`. A vajram
// call is a dependency, never an inline call, and its value is ignored. Like every facet, an
// unnamed facet runs once the values it reads are ready, not in the order it is written; the
// output waits for it and fails with its error.
computed_facet : dependency_declaration | field | unnamed_facet;
unnamed_facet : dependency_invocation | expr SEMI | err_stat;

field : ID COLON annotation* type FANOUT? ASSIGN expr SEMI;

dependency_declaration: ID COLON annotation* type FANOUT? ASSIGN dependency_invocation ;

dependency_invocation : dependency_call SEMI ;

dependency_call : FANOUT? ID '(' (dep_input_resolver SEMI)* dep_input_resolver? ')' (ERRABLE func_call)? annotated_logic_block* ;

annotated_logic_block: annotation*  logic_block;

// A block's value is its last expression, written without `;`.
logic_block: '{' statement* block_value? '}';

var_use: ID ERRABLE?;

completion_time: (SOON | LATER)?;

visibility: PUBLIC | PRIVATE;

inputs_decl: '(' inputs_list? ')';

// Inputs separated by `;` bind by name; inputs separated by `,` bind by position. A single input
// binds by position only when followed by `,`: `vj abs(x: int64,)`.
inputs_list : input_declaration ((SEMI | COMMA) input_declaration)* (SEMI | COMMA)? ;

annotation_field: ID COLON annotation* annotation_field_type (ASSIGN annotation_value)?;

// A batched input is marked with the `batched annotation, not a #grouper.
input_declaration: ID COLON annotation* input_type;

injection_decl: 'inject' '(' injections_list?')';

output_decl: COLON annotation* type;

injections_list : injection_declaration (SEMI injection_declaration)* SEMI? ;

injection_declaration: ID COLON annotation* injection_type;

grouper: HASH ID;

annotation: BACKTICK ID annotation_param_list?;

annotation_param_list : '(' ((annotation_arg COMMA)* annotation_arg COMMA?)? ')' ;

// An argument is named (`table(name = "x")`), or a single unnamed value (`target(VAJRAM)`).
annotation_arg: (ID ASSIGN)? annotation_value;

// Annotation arguments and parameter defaults must be compile-time constants, since compiler plugins
// read them before anything runs: literals, arrays, `+`/`mul` over constants, and named constants
// (enum constants, type references). No variables, calls or `new`. `mul` binds tighter than `+`.
annotation_value
    : annotation_value MUL annotation_value
    | annotation_value PLUS annotation_value
    | annotation_value_atom
    ;

annotation_value_atom
    : STRING_LITERAL
    | NUM_LITERAL
    | bool
    | annotation_array
    | qualifiedName
    | LPAREN annotation_value RPAREN
    ;

annotation_array: '[' (annotation_value (COMMA annotation_value)* COMMA?)? ']';

// `permit <usage> [impl:<level>]`. Usage: who may use (call) the element: a level - private (the same
// file), package (the same package), module (the compilation unit, the default), public - or a list
// of the elements allowed, in parentheses. `impl:` (only on traits and models): who may implement it.
permissions: PERMIT callers impl_permission?;

callers: LPAREN annotation* ID (COMMA annotation* ID)* RPAREN | annotation* permission_level;

impl_permission: IMPL COLON (permission_level | LPAREN ID (COMMA ID)* RPAREN);

permission_level: PUBLIC | PRIVATE | PACKAGE | MODULE;

// A leading `*` makes the declared value mutable (recursively): `*T x` on an input is a mutable
// borrow, and on a facet or local a mutable value.
nowType
    : vajram_type
    | MUTATION? non_param_type ('<' ((nowType COMMA)* nowType COMMA?)? '>')? (ERRABLE err_domain?)?
    | MUTATION? '[' nowType ']'
    ;

type
    : vajram_type
    | MUTATION? non_param_type ('<' ((type COMMA)* type COMMA?)? '>')? (completion_suffix err_domain?)?
    | MUTATION? '[' type ']'
    ;

// The type of a lambda: its head without a body, `vj (u: User): bool`. Inputs are named and typed, and
// the output type is required. With no inputs the list may be left out: `vj: Instant`. `*vj` is the
// type of a lambda that mutates what it captures.
vajram_type: MUTATION? VJ (LPAREN (vajram_type_input (COMMA vajram_type_input)* COMMA?)? RPAREN)? COLON type;

vajram_type_input: ID COLON type;

// An errable type's error domain, after its `?`, `~` or `~~`: `<NotFound, Unavailable>` (closed),
// `<>` (no local errors), `<err>` (open: any error) or `<_>` (inferred).
err_domain: '<' (err_domain_entry (COMMA err_domain_entry)* COMMA?)? '>';

err_domain_entry: ERR | ID (DOT ID)?;

input_type: nowType;

injection_type: nowType;

// Annotation parameters are constants: a primitive or string, or a list of those. (Enums and entities
// will be added here once the language can declare them.)
annotation_field_type: annotation_scalar_type | '[' annotation_field_type ']';

annotation_scalar_type: ID | STRING;

completion_suffix : ERRABLE | SOON | LATER ;

// `ID grouper` is a type generated for another vajram, e.g. `getFriends#req`.
non_param_type: ID grouper?
              | STRING
              | VOID
              | grouper
              ;

dep_input_resolver: dep_input_resolver_stat | dep_input_resolver_func;

dep_input_resolver_stat: (ID COMMA)* ID ASSIGN FANOUT? (resolver_value COMMA)* resolver_value;

// `*x` lends `x` to the dependency as a mutable borrow; the marker makes the possible change visible
// at the call site. Without it, the value is passed as an immutable borrow (or moved, for an `own
// input of a must-consume type).
// `*vj (...)` is a `*vj` lambda, not a lend of a `vj` lambda.
resolver_value: {!(_input.LA(1) == MUTATION && _input.LA(2) == VJ)}? MUTATION expr | expr;
dep_input_resolver_func: (ID COMMA)* ID ASSIGN FANOUT? '{' statement* block_value '}';

// A block's value: its last expression. A resolver that computes several inputs gives one value
// for each: `a, b = { x, y }`.
block_value: (expr COMMA)* expr;

// The output logic, after the facets:
// - A block of its own: `{ ... }` returns now, `~{ ... }` soon and `~~{ ... }` later. Its value is
//   its last expression, and declarations inside it are locals, never facets.
// - Or a single expression, written directly: the output, as if written in `{ }` (`{ x * 2 }` is
//   `{{ x * 2 }}`). Nothing at all is an empty output block.
// - A single vajram call, `{ f(...) }` or written directly, delegates the output to that vajram
//   (which may be soon, or have an effect). `(f(...))` is an inline call instead.
// Expressions and `err` statements written directly in the body before it are unnamed facets.
output_logic: LCURLY dependency_call SEMI? RCURLY
            | annotation* (SOON | LATER)? logic_block
            | dependency_call
            | block_value?
            ;

bool: TRUE | FALSE;
statement: assign_stat|err_stat;

// `err new OutOfRange(rating = r);` fails the element with an error model's value. (At the top of a
// file, `err` declares an error model instead.)
err_stat: ERR expr SEMI;
assign_stat: (local_declaration ASSIGN)? expr SEMI;

// A local variable may carry a completion marker (e.g. `x: Map<K, V>~`), unlike an input.
local_declaration: ID COLON annotation* type;

// Alternatives are listed from tightest to loosest binding: postfix accessors, then prefix `not`, then
// `mul div rem`, `+ sub`, the ordering comparisons, `isa` (a union's variant test, `p isa Card`, which may
// bind the variant's value, `p isa c: Card`, only as an `if` arm's condition), `eq` and `same`, `and`,
// `or`. A `not` written before a comparison operator negates that comparison (`a not eq b` is
// `not (a eq b)`). `eq` is semantic equality; `same` is physical sameness (contents for a value,
// identity for an object).
expr: var_use
    | STRING_LITERAL
    | NUM_LITERAL
    | FLOAT_LITERAL
    | bool
    | LPAREN expr RPAREN
    | func_chain
    | expr accessor func_chain
    | expr accessor ID
    | expr '::' ID
    | NOT expr
    | NEG expr
    | expr op=(MUL | DIV | REM) expr
    | expr op=(PLUS | SUB) expr
    | expr NOT? op=(LT | LE | GT | GE) expr
    | expr NOT? ISA (ID COLON)? ID
    | expr NOT? op=(IS_EQ | SAME) expr
    | expr op=AND expr
    | expr op=OR expr
    | new_model
    | if_expr
    | HASH? func_call_in_output_logic
    | NEW HASH? func_call_in_output_logic
    | grouper
    | array_expr
    | lambda
    ;

// A lambda: a vajram without a name, `vj (x) x mul 2`. Its body is one expression or one block, and
// runs as far as an expression can, so a lambda binds loosest of all. The token after `vj` decides
// the form: a `(` always opens the input list, so a body in parentheses needs an empty list first,
// `vj () (a + b)`. With no inputs the list may be left out: `vj now()`, `vj { ... }`, and with an
// output type `vj: int32 { ... }`. A written output type takes a block body (checked when the tree is
// built, for a clear error). `*vj` marks a lambda that mutates what it captures.
//
// So that a `(` after `vj` always takes the first alternative, that alternative accepts any expression
// in the parentheses and an absent body; the tree builder rejects both, suggesting `vj () (a + b)` for
// `vj (a + b)`. The predicate keeps the last alternative from taking a `(` when both could match.
lambda
    : MUTATION? VJ LPAREN lambda_inputs_or_body? RPAREN (COLON type)? lambda_body?
    | MUTATION? VJ COLON type lambda_body
    | MUTATION? VJ {_input.LA(1) != LPAREN && _input.LA(1) != COLON}? lambda_body
    ;

// An input list, or (an error) a body written where the input list goes.
lambda_inputs_or_body: lambda_inputs | expr ;

lambda_inputs: lambda_input (COMMA lambda_input)* ;

// An input's type may be left out, to be inferred from where the lambda is used.
lambda_input: ID (COLON type)? ;

lambda_body: logic_block | expr ;

// Creates a model by naming its fields, e.g. `new Money(amountMinor = 5; currency = usd)`. A model
// declared inside a union is named through it: `new Payment.Cash(amount = 5)`, `new Payment.Unknown()`.
new_model: NEW ID LPAREN model_arg (SEMI model_arg)* SEMI? RPAREN
         | NEW ID DOT ID LPAREN (model_arg (SEMI model_arg)* SEMI?)? RPAREN
         ;

// A conditional: arms of `condition) { block }`, tried in order, then `else { block }` (required
// unless the arms are an exhaustive `isa` test). With one arm, the condition is any bool. With
// several, the first is `subject op operand` and each later arm gives only a new operand for the same
// subject and operator: `if (score ge 8) {..} 4) {..} else {..}`,
// `if (s isa c: Circle) {..} r: Rect) {..} Unknown) {..}`. In an `isa` test, a later arm `_)` or
// `v: _)` is a catch-all for the remaining variants.
// Handling an errable value: `if (r? isa err { n: NotFound) {..} e: _) {..} } s: Statement) {..} nil) {..}`.
// The arms are the value's (`s: Statement)`, or `v: _)` for the whole value), one `err { ... }` group
// of error arms, and `nil)`.
if_expr: IF LPAREN ID ERRABLE ISA handle_arm+ (ELSE logic_block)?
       | IF LPAREN (if_condition RPAREN logic_block)+ (ELSE logic_block)?
       ;

handle_arm: ERR LCURLY (if_condition RPAREN logic_block)+ RCURLY
          | if_condition RPAREN logic_block
          ;

// `r: Rect`: a later arm of an `isa` test, naming a variant and its binding. `Rect)` alone matches
// without binding, `_)` is a catch-all, and `v: _)` a catch-all that binds. An error arm may name a
// model declared inside an error union: `f: SettingError.Forbidden`.
// Anything else is an expression.
if_condition: ID COLON arm_type | STRING | expr;

arm_type: ID (DOT ID)? | STRING;

model_arg: ID ASSIGN expr;

array_expr: '[' (expr COMMA)* expr? ']';

// `.*` calls a method that mutates its value, lending the value as a mutable borrow:
// `acc.*deposit(amountMinor = 150)`.
accessor : (SOON | ERRABLE | DOT | DOT MUTATION | SOON DOT | ERRABLE DOT | SOON ERRABLE DOT | SOON ERRABLE);

func_chain: (func_call_in_output_logic accessor)* func_call_in_output_logic;

func_call_in_output_logic: ID param_list;

func_call: ID param_list;

// Arguments are named (`f(a = 1; b = x)`, for inputs declared with `;`) or positional (`f(1, x)`, for
// inputs declared with `,`, and for methods); a call never mixes the two.
param_list : '(' (named_arg (SEMI named_arg)* SEMI? | (expr COMMA)* expr COMMA?)? ')' ;

named_arg : ID ASSIGN expr ;

NOT : 'not' ;
IF : 'if' ;
ISA : 'isa' ;
ELSE : 'else' ;
ASSIGN : '=' ;
PLUS : '+';
// `*` marks mutability (`*T x`, and `*x` to lend a mutable borrow); multiplication is `mul`.
MUTATION : '*';
COMMA : ',' ;
COLON : ':' ;
SEMI : ';' ;
LPAREN : '(' ;
RPAREN : ')' ;
LCURLY : '{' ;
RCURLY : '}' ;
HASH : '#' ;

IS_EQ : 'eq' ;
SAME : 'same' ;
MUL : 'mul' ;
SUB : 'sub' ;
// Numeric negation, a prefix operator: `neg b`.
NEG : 'neg' ;
DIV : 'div' ;
REM : 'rem' ;
LT : 'lt' ;
LE : 'le' ;
GT : 'gt' ;
GE : 'ge' ;
AND : 'and' ;
OR : 'or' ;
VJ : 'vj' ;
TYPE : 'type' ;
MODEL : 'model' ;
NEW : 'new' ;
IMPL: 'impl';
END: 'end';
ERR: 'err';
FROM: 'from';

PUBLIC: 'public';
PRIVATE: 'private';
MODULE: 'module';
PERMIT: 'permit';
PACKAGE: 'package';
IMPORT: 'import';

FANOUT : '...';
ERRABLE: '?';
SOON : '~';
LATER : '~~';
DOT: '.';
BACKTICK: '`';

// A leading `-` belongs to the literal; there is no unary minus on expressions.
FLOAT_LITERAL : '-'? [0-9]+ '.' [0-9]+ ([eE] [+-]? [0-9]+)? | '-'? [0-9]+ [eE] [+-]? [0-9]+ ;
NUM_LITERAL : '-'? [0-9]+ ;
TRUE : 'true' ;
FALSE : 'false' ;
STRING: 'string' ;
VOID: 'void' ;
STRING_LITERAL:     '"' (~["\\\r\n])* '"';
ID: [_] | [a-zA-Z][a-zA-Z_0-9]* ;
LINE_COMMENT: '//' ~[\r\n]* -> skip;
WS: [ \t\n\r\f]+ -> skip ;
