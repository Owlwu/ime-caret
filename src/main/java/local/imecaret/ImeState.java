package local.imecaret;

/**
 * 输入法 / 键盘的组合状态，决定光标颜色。
 */
public enum ImeState {
    /** 英文（含 Vim Normal 模式） - 绿色 */
    ENGLISH,
    /** 中文 - 红色 */
    CHINESE,
    /** CapsLock 锁定 - 黄色，优先级最高 */
    CAPS_LOCK
}
