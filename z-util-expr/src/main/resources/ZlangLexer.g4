/*
 * ZScript Lexer G4（DynamicLexer 方言）
 * 词法与语法均由 .g4 驱动：本文件负责切分 token（含关键字、多字符运算符），
 * 语法层见 ZlangParser.g4。
 * 注释：块注释受方言无非贪婪限制，由词法适配层做引号感知预剥离。
 */
lexer grammar ZlangLexer;

// 多字符运算符（长度优先，等长按声明顺序）
EQ: '==';
NEQ: '!=';
NEQ2: '<>';
LTE: '<=';
GTE: '>=';
AND: '&&';
OR: '||';
RANGE: '..';
ELVIS: '?:';
DOTQ: '?.';
COALESCE: '??';
POW: '**';
PLUS_ASSIGN: '+=';
MINUS_ASSIGN: '-=';
STAR_ASSIGN: '*=';
SLASH_ASSIGN: '/=';
PERCENT_ASSIGN: '%=';
ARROW: '->';

// 关键字（须在 IDENT 之前；等长时按声明顺序优先）
KW_IF: 'if';
KW_ELIF: 'elif';
KW_ELSE: 'else';
KW_WHILE: 'while';
KW_FOR: 'for';
KW_IN: 'in';
KW_FN: 'fn';
KW_RETURN: 'return';
KW_BREAK: 'break';
KW_CONTINUE: 'continue';
KW_TRUE: 'true';
KW_FALSE: 'false';
KW_NULL: 'null';
KW_NOT: 'not';
KW_AND: 'and';
KW_OR: 'or';
// AI-friendly 契约与元信息关键字
KW_CHECK: 'check';
KW_REQUIRE: 'require';
KW_ENSURE: 'ensure';
KW_CAPS: 'caps';
KW_INTENT: 'intent';
// 脚本执行：异常 / 多分支 / 模块
KW_TRY: 'try';
KW_CATCH: 'catch';
KW_FINALLY: 'finally';
KW_THROW: 'throw';
KW_SWITCH: 'switch';
KW_CASE: 'case';
KW_DEFAULT: 'default';
KW_IMPORT: 'import';
KW_EXPORT: 'export';
KW_AS: 'as';
KW_FROM: 'from';

// 单字符符号
ASSIGN: '=';
LT: '<';
GT: '>';
PLUS: '+';
MINUS: '-';
STAR: '*';
SLASH: '/';
PERCENT: '%';
NOT: '!';
QUESTION: '?';
COLON: ':';
DOT: '.';
COMMA: ',';
SEMICOLON: ';';
LPAREN: '(';
RPAREN: ')';
LBRACKET: '[';
RBRACKET: ']';
LBRACE: '{';
RBRACE: '}';

// 字符串原文整段（含 {expr} / ${expr} 插值，片段化在编译层）
DqString: '"' ([^"\\\n\r] | '\\' .)* '"';
SqString: '\'' [^'\\\n\r]* '\'';

// 数字（负号由语法层一元运算处理；DOUBLE 兼容科学计数法以便 SQL 数字字面量）
DOUBLE: [0-9]+ '.' [0-9]+ ([eE] [+-]? [0-9]+)? | [0-9]+ [eE] [+-]? [0-9]+;
INT: [0-9]+;

// SQL 关键字（大小写不敏感；须在 IDENT 之前。与 zlang 小写关键字重叠的
// 词（from/as/in/and/or/not/null/true/false/case/else）小写仍由上方 KW_* 规则优先命中，
// 其余大小写形态由本组 SQL_* 规则承接；脚本标识符位置通过语法 ident 规则兼容）
SQL_DISTINCT: [dD][iI][sS][tT][iI][nN][cC][tT];
SQL_BETWEEN: [bB][eE][tT][wW][eE][eE][nN];
SQL_IS: [iI][sS];
SQL_NOT: [nN][oO][tT];
SQL_NULL: [nN][uU][lL][lL];
SQL_TRUE: [tT][rR][uU][eE];
SQL_FALSE: [fF][aA][lL][sS][eE];
SQL_SELECT: [sS][eE][lL][eE][cC][tT];
SQL_INSERT: [iI][nN][sS][eE][rR][tT];
SQL_UPDATE: [uU][pP][dD][aA][tT][eE];
SQL_DELETE: [dD][eE][lL][eE][tT][eE];
SQL_FROM: [fF][rR][oO][mM];
SQL_WHERE: [wW][hH][eE][rR][eE];
SQL_ORDER: [oO][rR][dD][eE][rR];
SQL_GROUP: [gG][rR][oO][uU][pP];
SQL_HAVING: [hH][aA][vV][iI][nN][gG];
SQL_LIMIT: [lL][iI][mM][iI][tT];
SQL_OFFSET: [oO][fF][fF][sS][eE][tT];
SQL_JOIN: [jJ][oO][iI][nN];
SQL_INNER: [iI][nN][nN][eE][rR];
SQL_LEFT: [lL][eE][fF][tT];
SQL_RIGHT: [rR][iI][gG][hH][tT];
SQL_FULL: [fF][uU][lL][lL];
SQL_CROSS: [cC][rR][oO][sS][sS];
SQL_ON: [oO][nN];
SQL_AND: [aA][nN][dD];
SQL_OR: [oO][rR];
SQL_AS: [aA][sS];
SQL_BY: [bB][yY];
SQL_ASC: [aA][sS][cC];
SQL_DESC: [dD][eE][sS][cC];
SQL_IN: [iI][nN];
SQL_LIKE: [lL][iI][kK][eE];
SQL_EXISTS: [eE][xX][iI][sS][tT][sS];
SQL_CAST: [cC][aA][sS][tT];
SQL_CASE: [cC][aA][sS][eE];
SQL_WHEN: [wW][hH][eE][nN];
SQL_THEN: [tT][hH][eE][nN];
SQL_ELSE: [eE][lL][sS][eE];
SQL_END: [eE][nN][dD];
SQL_UNION: [uU][nN][iI][oO][nN];
SQL_ALL: [aA][lL][lL];
SQL_INTO: [iI][nN][tT][oO];
SQL_VALUES: [vV][aA][lL][uU][eE][sS];
SQL_SET: [sS][eE][tT];
SQL_OVER: [oO][vV][eE][rR];
SQL_PARTITION: [pP][aA][rR][tT][iI][tT][iI][oO][nN];
SQL_SEPARATOR: [sS][eE][pP][aA][rR][aA][tT][oO][rR];
SQL_INTERVAL: [iI][nN][tT][eE][rR][vV][aA][lL];

// 标识符
IDENT: [a-zA-Z_$] [a-zA-Z0-9_$]*;

// 行注释（字符串内 // 被 DqString 整段优先，longest-match 安全）
LineComment: '//' [^\n\r]* -> channel(HIDDEN);
NEWLINE: '\r'? '\n';
Space: [ \t]+ -> channel(HIDDEN);
AnyChar: .;
