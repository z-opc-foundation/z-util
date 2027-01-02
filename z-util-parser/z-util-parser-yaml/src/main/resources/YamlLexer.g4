/*
 * YAML Lexer G4（DynamicLexer 方言）
 * 词法只负责「切对」：Indent 携带换行+缩进列、结构符号、引号串整段、
 * plain 段（无空白无结构符）。plain 标量的跨段拼接、类型判定、
 * 值文本重构（原文切片）与缩进块语法由解析层负责。
 */
lexer grammar YamlLexer;

// 逻辑行分隔 + 缩进（value = 换行符及行首空白原文，解析层取空白长度为缩进列）
Indent: '\r'? '\n' [ \t]*;

// 文档分隔符
DocStart: '---';
DocEnd: '...';

// 块标量头（chomping/显式缩进由解析层消费后续同行文本）
BlockScalarStart: '|' | '>';
// 块序列项
Dash: '-';

LBracket: '[';
RBracket: ']';
LBrace: '{';
RBrace: '}';
Comma: ',';
Colon: ':';

// 引号串整段识别（原文含引号，剥离与转义还原在解析层）
DqString: '"' ([^\\"\n\r] | '\\' .)* '"';
SqString: '\'' [^'\n\r]* '\'';

// 行注释（# 前空白由 Scalar 段间空白保证，注释判定由解析层按原文定界）
Comment: '#' [^\n\r]* -> channel(HIDDEN);

// plain 段：无空白、无结构符、无 #（段间空白由解析层按原文还原）
// （DynamicLexer 字符类转译不支持字面方括号，[ ] 由结构 token 优先匹配）
Scalar: [^ \t\n\r#:'"{}|>&*,\-]+;

AnyChar: .;
