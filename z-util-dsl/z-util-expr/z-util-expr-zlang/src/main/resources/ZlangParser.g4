/*
 * ZScript Parser G4（G4TreeParser 方言）
 * 语法树按规则名嵌套；编译层（ZHandler 枚举）按节点类型分发产执行码。
 * 语句分隔：NEWLINE / SEMICOLON 由 program/block 的 content 规则吸收。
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
    : KW_CAPS LBRACKET (IDENT (COMMA IDENT)*)? RBRACKET
    ;

intentStmt
    : KW_INTENT (DqString | SqString)
    ;

// ---------------- 异常 / 多分支 / 模块 ----------------

tryStmt
    : KW_TRY block (NEWLINE | SEMICOLON)* (catchClause (NEWLINE | SEMICOLON)*)? finallyClause?
    ;

catchClause
    : KW_CATCH (NEWLINE | SEMICOLON)* (LPAREN IDENT RPAREN)? (NEWLINE | SEMICOLON)* block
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
    : KW_IMPORT IDENT (KW_AS IDENT)?
    | KW_IMPORT LBRACE (NEWLINE | SEMICOLON)* importSpec
        ((COMMA | NEWLINE | SEMICOLON)* importSpec)* (COMMA | NEWLINE | SEMICOLON)* RBRACE KW_FROM IDENT
    ;

importSpec
    : IDENT (KW_AS IDENT)?
    ;

exportStmt
    : KW_EXPORT KW_FN IDENT paramList block
    | KW_EXPORT IDENT ASSIGN expression
    | KW_EXPORT LBRACE (NEWLINE | SEMICOLON)* (exportSpec
        ((COMMA | NEWLINE | SEMICOLON)* exportSpec)* (COMMA | NEWLINE | SEMICOLON)*)? RBRACE (KW_FROM IDENT)?
    | KW_EXPORT STAR (KW_AS IDENT)? KW_FROM IDENT
    ;

exportSpec
    : IDENT (KW_AS IDENT)?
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
    : KW_FOR LPAREN IDENT KW_IN expression RPAREN block
    | KW_FOR IDENT KW_IN expression block
    ;

fnDecl
    : KW_FN IDENT paramList block
    ;

paramList
    : LPAREN (IDENT (COMMA IDENT)*)? RPAREN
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
    : comparison ((EQ | NEQ) comparison)*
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
    | (DOT | DOTQ) IDENT (LPAREN argList? RPAREN)?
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
    | IDENT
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
    : IDENT COLON expression
    | (DqString | SqString) COLON expression
    | INT COLON expression
    | DOUBLE COLON expression
    | expression COLON expression
    ;

fnExpr
    : KW_FN IDENT? paramList block
    ;

lambdaExpr
    : IDENT ARROW expression
    | paramList ARROW expression
    ;
