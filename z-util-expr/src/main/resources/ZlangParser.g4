/*
 * ZScript Parser G4（G4TreeParser 方言）
 * 语法树按规则名嵌套；编译层（ZHandler 枚举）按节点类型分发产执行码。
 * 语句分隔：NEWLINE / SEMICOLON 由 program/block 的 content 规则吸收。
 * SQL 融合：SQL 关键字为大小写不敏感软关键字（词法 SQL_*），
 * 标识符位置通过 ident 规则兼容，业务代码与 SQL 语句可在同一脚本内混写。
 */
parser grammar ZlangParser;

options { tokenVocab=ZlangLexer; }

// ---------------- 程序与块 ----------------

program
    : content EOF
    ;

block
    : LBRACE content RBRACE
    ;

content
    : (statement | NEWLINE | SEMICOLON)*
    ;

// ---------------- 语句 ----------------

statement
    : ifStmt
    | whileStmt
    | forStmt
    | fnDecl
    | returnStmt
    | breakStmt
    | continueStmt
    | checkStmt
    | requireStmt
    | ensureStmt
    | capsStmt
    | intentStmt
    | tryStmt
    | throwStmt
    | switchStmt
    | importStmt
    | exportStmt
    | block
    | assignment
    | exprStmt
    ;

// ---------------- 标识符（软关键字：脚本标识符位置兼容 SQL 关键字） ----------------

ident
    : IDENT
    | SQL_DISTINCT | SQL_BETWEEN | SQL_IS | SQL_NOT | SQL_NULL | SQL_TRUE | SQL_FALSE
    | SQL_SELECT | SQL_INSERT | SQL_UPDATE | SQL_DELETE | SQL_FROM | SQL_WHERE
    | SQL_ORDER | SQL_GROUP | SQL_HAVING | SQL_LIMIT | SQL_OFFSET | SQL_JOIN
    | SQL_INNER | SQL_LEFT | SQL_RIGHT | SQL_FULL | SQL_CROSS | SQL_ON | SQL_AND | SQL_OR
    | SQL_AS | SQL_BY | SQL_ASC | SQL_DESC | SQL_IN | SQL_LIKE | SQL_EXISTS | SQL_CAST
    | SQL_CASE | SQL_WHEN | SQL_THEN | SQL_ELSE | SQL_END | SQL_UNION | SQL_ALL
    | SQL_INTO | SQL_VALUES | SQL_SET | SQL_OVER | SQL_PARTITION | SQL_SEPARATOR | SQL_INTERVAL
    ;

// ---------------- AI-friendly 契约 / 能力 / 意图 ----------------

checkStmt
    : KW_CHECK expression (COLON expression)?
    ;

requireStmt
    : KW_REQUIRE expression (COLON expression)?
    ;

ensureStmt
    : KW_ENSURE expression (COLON expression)?
    ;

capsStmt
    : KW_CAPS LBRACKET (ident (COMMA ident)*)? RBRACKET
    ;

intentStmt
    : KW_INTENT (DqString | SqString)
    ;

// ---------------- 异常 / 多分支 / 模块 ----------------

tryStmt
    : KW_TRY block (NEWLINE | SEMICOLON)* (catchClause (NEWLINE | SEMICOLON)*)? finallyClause?
    ;

catchClause
    : KW_CATCH (NEWLINE | SEMICOLON)* (LPAREN ident RPAREN)? (NEWLINE | SEMICOLON)* block
    ;

finallyClause
    : KW_FINALLY block
    ;

throwStmt
    : KW_THROW expression
    ;

switchStmt
    : KW_SWITCH expression LBRACE switchContent RBRACE
    ;

switchContent
    : (NEWLINE | SEMICOLON | switchLabel | statement)*
    ;

switchLabel
    : KW_CASE expression COLON
    | KW_DEFAULT COLON
    ;

importStmt
    : KW_IMPORT ident (KW_AS ident)?
    | KW_IMPORT LBRACE (NEWLINE | SEMICOLON)* importSpec
        ((COMMA | NEWLINE | SEMICOLON)* importSpec)* (COMMA | NEWLINE | SEMICOLON)* RBRACE KW_FROM ident
    ;

importSpec
    : ident (KW_AS ident)?
    ;

exportStmt
    : KW_EXPORT KW_FN ident paramList block
    | KW_EXPORT ident ASSIGN expression
    | KW_EXPORT LBRACE (NEWLINE | SEMICOLON)* (exportSpec
        ((COMMA | NEWLINE | SEMICOLON)* exportSpec)* (COMMA | NEWLINE | SEMICOLON)*)? RBRACE (KW_FROM ident)?
    | KW_EXPORT STAR (KW_AS ident)? KW_FROM ident
    ;

exportSpec
    : ident (KW_AS ident)?
    ;

ifStmt
    : KW_IF expression block elifClause* elseClause?
    ;

elifClause
    : (NEWLINE | SEMICOLON)* (KW_ELIF | KW_ELSE KW_IF) expression block
    ;

elseClause
    : (NEWLINE | SEMICOLON)* KW_ELSE block
    ;

whileStmt
    : KW_WHILE expression block
    ;

forStmt
    : KW_FOR LPAREN ident KW_IN expression RPAREN block
    | KW_FOR ident KW_IN expression block
    ;

fnDecl
    : KW_FN ident paramList block
    ;

paramList
    : LPAREN (ident (COMMA ident)*)? RPAREN
    ;

returnStmt
    : KW_RETURN expression?
    ;

breakStmt
    : KW_BREAK
    ;

continueStmt
    : KW_CONTINUE
    ;

assignment
    : expression assignOp expression
    ;

assignOp
    : ASSIGN
    | PLUS_ASSIGN
    | MINUS_ASSIGN
    | STAR_ASSIGN
    | SLASH_ASSIGN
    | PERCENT_ASSIGN
    ;

exprStmt
    : expression
    ;

// ---------------- 表达式 ----------------

expression
    : lambdaExpr
    | ternary
    ;

ternary
    : coalesce (QUESTION expression COLON ternary | ELVIS ternary)?
    ;

coalesce
    : logicalOr (COALESCE logicalOr)*
    ;

logicalOr
    : logicalAnd ((OR | KW_OR) logicalAnd)*
    ;

logicalAnd
    : equality ((AND | KW_AND) equality)*
    ;

equality
    : comparison ((EQ | NEQ | NEQ2) comparison)*
    ;

comparison
    : rangeExpr ((LT | GT | LTE | GTE | KW_IN) rangeExpr)*
    ;

rangeExpr
    : additive (RANGE additive)?
    ;

additive
    : multiplicative ((PLUS | MINUS) multiplicative)*
    ;

multiplicative
    : unary ((STAR | SLASH | PERCENT) unary)*
    ;

unary
    : (MINUS | NOT | KW_NOT) unary
    | power
    ;

power
    : postfix (POW unary)?
    ;

postfix
    : primary postfixSuffix*
    ;

postfixSuffix
    : LPAREN argList? RPAREN
    | LBRACKET expression RBRACKET
    | (DOT | DOTQ) ident (LPAREN argList? RPAREN)?
    ;

argList
    : expression (COMMA expression)*
    ;

primary
    : INT
    | DOUBLE
    | (DqString | SqString)
    | KW_TRUE
    | KW_FALSE
    | KW_NULL
    | sqlStmt
    | ident
    | LPAREN expression RPAREN
    | listLiteral
    | mapLiteral
    | fnExpr
    ;

listLiteral
    : LBRACKET (NEWLINE | SEMICOLON)* (expression ((COMMA | NEWLINE | SEMICOLON)* expression)*)? (COMMA | NEWLINE | SEMICOLON)* RBRACKET
    ;

mapLiteral
    : LBRACE (NEWLINE | SEMICOLON)* (mapEntry ((COMMA | NEWLINE | SEMICOLON)* mapEntry)*)? (COMMA | NEWLINE | SEMICOLON)* RBRACE
    ;

mapEntry
    : ident COLON expression
    | (DqString | SqString) COLON expression
    | INT COLON expression
    | DOUBLE COLON expression
    | expression COLON expression
    ;

fnExpr
    : KW_FN ident? paramList block
    ;

lambdaExpr
    : ident ARROW expression
    | paramList ARROW expression
    ;

// ---------------- SQL：内嵌 SELECT / INSERT / UPDATE / DELETE ----------------
// 非左递归结构镜像 SqlAstBuilder 递归下降语义；编译期按 AST 叶子 token 重建规范 SQL 文本
// 并收集表变量名，运行时经 __zlang_sql__ 交给内存虚拟表引擎执行。

sqlStmt
    : sqlSelectStmt
    | sqlInsertStmt
    | sqlUpdateStmt
    | sqlDeleteStmt
    ;

sqlNl
    : NEWLINE*
    ;

sqlSelectStmt
    : sqlSelectBranch (sqlNl? SQL_UNION sqlNl? sqlUnionOption? sqlSelectBranch)*
      sqlOrderClause? sqlLimitClause? sqlOffsetOnlyClause?
    ;

sqlUnionOption
    : SQL_ALL
    | SQL_DISTINCT
    ;

sqlSelectBranch
    : SQL_SELECT sqlNl? sqlDistinctKw? sqlSelectItem (COMMA sqlNl? sqlSelectItem)*
      sqlFromClause
      sqlJoinClause*
      (sqlNl? SQL_WHERE sqlNl? sqlOrExpr)?
      (sqlNl? SQL_GROUP sqlNl? SQL_BY sqlNl? sqlExprList)?
      (sqlNl? SQL_HAVING sqlNl? sqlOrExpr)?
    ;

sqlDistinctKw
    : SQL_DISTINCT
    ;

sqlSelectItem
    : (STAR | sqlName DOT STAR)
    | sqlExpr sqlAlias?
    ;

sqlAlias
    : (SQL_AS | KW_AS) IDENT
    | IDENT
    ;

sqlFromClause
    : sqlNl? (SQL_FROM | KW_FROM) sqlNl? sqlTableFactor
    ;

sqlTableFactor
    : LPAREN sqlNl? sqlSelectStmt sqlNl? RPAREN sqlTableAlias?
    | sqlTableName sqlTableAlias?
    ;

sqlTableAlias
    : (SQL_AS | KW_AS) IDENT
    | IDENT
    ;

sqlTableName
    : IDENT
    ;

sqlJoinClause
    : sqlNl? sqlJoinType? SQL_JOIN sqlNl? sqlTableFactor (SQL_ON sqlNl? sqlOrExpr)?
    ;

sqlJoinType
    : SQL_INNER
    | SQL_LEFT
    | SQL_RIGHT
    | SQL_FULL
    | SQL_CROSS
    ;

sqlOrderClause
    : sqlNl? SQL_ORDER sqlNl? SQL_BY sqlNl? sqlOrderList
    ;

sqlOrderList
    : sqlSortKey (COMMA sqlNl? sqlSortKey)*
    ;

sqlSortKey
    : sqlExpr (SQL_DESC | SQL_ASC)?
    ;

sqlLimitClause
    : sqlNl? SQL_LIMIT sqlNl? INT (sqlNl? SQL_OFFSET sqlNl? INT)?
    ;

sqlOffsetOnlyClause
    : sqlNl? SQL_OFFSET sqlNl? INT
    ;

// ---------------- SQL 表达式 ----------------

sqlExpr
    : sqlOrExpr
    ;

sqlExprList
    : sqlExpr (COMMA sqlNl? sqlExpr)*
    ;

sqlOrExpr
    : sqlAndExpr (sqlNl? sqlOrOp sqlNl? sqlAndExpr)*
    ;

sqlOrOp
    : SQL_OR
    | KW_OR
    ;

sqlAndExpr
    : sqlNotExpr (sqlNl? sqlAndOp sqlNl? sqlNotExpr)*
    ;

sqlAndOp
    : SQL_AND
    | KW_AND
    ;

sqlNotExpr
    : sqlNotOp sqlComparisonExpr
    | sqlComparisonExpr
    ;

sqlNotOp
    : SQL_NOT
    | KW_NOT
    ;

sqlComparisonExpr
    : sqlAddSubExpr
      ( SQL_BETWEEN sqlAddSubExpr sqlAndOp sqlAddSubExpr
      | SQL_IS sqlNotOp? sqlNullKw
      | sqlNotOp sqlInKw LPAREN sqlNl? (sqlSelectStmt | sqlExprList) sqlNl? RPAREN
      | sqlInKw LPAREN sqlNl? (sqlSelectStmt | sqlExprList) sqlNl? RPAREN
      | (ASSIGN | EQ | NEQ | NEQ2 | LT | GT | LTE | GTE | SQL_LIKE) sqlAddSubExpr
      )?
    ;

sqlInKw
    : SQL_IN
    | KW_IN
    ;

sqlNullKw
    : SQL_NULL
    | KW_NULL
    ;

sqlAddSubExpr
    : sqlMulDivExpr ((PLUS | MINUS) sqlNl? sqlMulDivExpr)*
    ;

sqlMulDivExpr
    : sqlUnaryExpr ((STAR | SLASH | PERCENT) sqlNl? sqlUnaryExpr)*
    ;

sqlUnaryExpr
    : (MINUS | PLUS) sqlAtom
    | sqlAtom
    ;

sqlAtom
    : INT
    | DOUBLE
    | SqString
    | sqlNullKw
    | KW_TRUE
    | SQL_TRUE
    | KW_FALSE
    | SQL_FALSE
    | LPAREN sqlNl? sqlOrExpr sqlNl? RPAREN
    | sqlCaseExpr
    | sqlCastExpr
    | STAR
    | sqlIdentifierOrFunction
    ;

sqlCaseExpr
    : (SQL_CASE | KW_CASE) sqlNl? sqlOrExpr?
      (SQL_WHEN sqlNl? sqlOrExpr sqlNl? SQL_THEN sqlNl? sqlOrExpr)+
      ((SQL_ELSE | KW_ELSE) sqlNl? sqlOrExpr)?
      sqlNl? SQL_END
    ;

sqlCastExpr
    : SQL_CAST LPAREN sqlNl? sqlOrExpr (SQL_AS | KW_AS) sqlName sqlNl? RPAREN
    ;

sqlIdentifierOrFunction
    : sqlIntervalLiteral
    | sqlName LPAREN sqlNl? sqlFuncArgs sqlNl? RPAREN sqlWindowSpec?
    | sqlName DOT STAR
    | sqlName DOT sqlName LPAREN sqlNl? sqlFuncArgs sqlNl? RPAREN
    | sqlName DOT sqlName
    | sqlName
    ;

sqlName
    : IDENT
    ;

sqlIntervalLiteral
    : SQL_INTERVAL MINUS? (INT | DOUBLE) sqlName
    ;

sqlFuncArgs
    : SQL_DISTINCT? sqlExprList? (SQL_SEPARATOR sqlNl? sqlExpr)?
    ;

sqlWindowSpec
    : SQL_OVER LPAREN sqlNl?
      (SQL_PARTITION sqlNl? SQL_BY sqlNl? sqlExprList)?
      (SQL_ORDER sqlNl? SQL_BY sqlNl? sqlOrderList)?
      sqlNl? RPAREN
    ;

// ---------------- SQL DML ----------------

sqlInsertStmt
    : SQL_INSERT sqlNl? (SQL_INTO sqlNl?)? sqlTableName sqlNl?
      (LPAREN sqlNl? sqlNameList sqlNl? RPAREN sqlNl?)?
      SQL_VALUES sqlNl? sqlValueRow (COMMA sqlNl? sqlValueRow)*
    ;

sqlNameList
    : sqlName (COMMA sqlNl? sqlName)*
    ;

sqlValueRow
    : LPAREN sqlNl? sqlExprList sqlNl? RPAREN
    ;

sqlUpdateStmt
    : SQL_UPDATE sqlNl? sqlTableName sqlTableAlias? sqlNl? SQL_SET sqlNl?
      sqlAssign (COMMA sqlNl? sqlAssign)*
      (sqlNl? SQL_WHERE sqlNl? sqlOrExpr)?
    ;

sqlAssign
    : sqlName (DOT sqlName)? (ASSIGN | EQ) sqlNl? sqlOrExpr
    ;

sqlDeleteStmt
    : SQL_DELETE sqlNl? (SQL_FROM | KW_FROM) sqlNl? sqlTableName
      (sqlNl? SQL_WHERE sqlNl? sqlOrExpr)?
    ;
