/*
 * ZScript Lexer G4（DynamicLexer 方言）
 * 符号与字面量切分；关键字判定、字符串去引号/转义还原与花括号插值片段化
 * 由解析层（ZTokenizer 适配器）负责。块注释受方言非贪婪限制，
 * 由适配器做引号感知预剥离（G4 注释内不得出现字面闭合符）。
 */
lexer grammar ZlangLexer;

// 多字符运算符
EQ: '==';
NEQ: '!=';
LTE: '<=';
GTE: '>=';
AND: '&&';
OR: '||';
RANGE: '..';
ELVIS: '?:';
DOTQ: '?.';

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

// 字符串原文整段（含插值 {expr}，片段化在解析层）
DqString: '"' ([^"\\\n\r] | '\\' .)* '"';
SqString: '\'' [^'\\\n\r]* '\'';

// 数字（负号由解析层一元运算处理）
DOUBLE: [0-9]+ '.' [0-9]+;
INT: [0-9]+;

// 标识符
IDENT: [a-zA-Z_$] [a-zA-Z0-9_$]*;

// 行注释（字符串内 // 被 DqString 整段优先，longest-match 安全）
LineComment: '//' [^\n\r]* -> channel(HIDDEN);
NEWLINE: '\r'? '\n';
Space: [ \t]+ -> channel(HIDDEN);
AnyChar: .;
