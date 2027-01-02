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

// 数字（负号由语法层一元运算处理）
DOUBLE: [0-9]+ '.' [0-9]+;
INT: [0-9]+;

// 标识符
IDENT: [a-zA-Z_$] [a-zA-Z0-9_$]*;

// 行注释（字符串内 // 被 DqString 整段优先，longest-match 安全）
LineComment: '//' [^\n\r]* -> channel(HIDDEN);
NEWLINE: '\r'? '\n';
Space: [ \t]+ -> channel(HIDDEN);
AnyChar: .;
