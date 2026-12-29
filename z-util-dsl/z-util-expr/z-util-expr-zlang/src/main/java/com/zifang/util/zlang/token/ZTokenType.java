package com.zifang.util.zlang.token;

/**
 * ZScript 词法单元类型
 */
public enum ZTokenType {
    // 字面量
    INT, DOUBLE, STRING, INTERP_STRING,
    // 标识符与关键字
    IDENT,
    KW_IF, KW_ELIF, KW_ELSE, KW_WHILE, KW_FOR, KW_IN, KW_FN, KW_RETURN,
    KW_BREAK, KW_CONTINUE, KW_TRUE, KW_FALSE, KW_NULL,
    // 运算符与标点
    PLUS, MINUS, STAR, SLASH, PERCENT,
    ASSIGN, EQ, NEQ, LT, GT, LTE, GTE,
    AND, OR, NOT, QUESTION, COLON,
    DOT, COMMA, SEMICOLON,
    LPAREN, RPAREN, LBRACKET, RBRACKET, LBRACE, RBRACE,
    RANGE, ELVIS, DOTQ,
    NEWLINE,
    EOF
}
