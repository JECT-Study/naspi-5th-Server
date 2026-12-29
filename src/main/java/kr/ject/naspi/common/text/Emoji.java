package kr.ject.naspi.common.text;

/**
 * 사용자 입력의 이모지 판별.
 *
 * <p>화면에 그림으로 표시되는 문자만 이모지로 본다. 유니코드 이모지 속성에는 숫자, {@code #}, {@code ©},
 * {@code ♥}처럼 글자로 표시되는 문자도 들어 있으므로, 이런 문자는 이모지 표시를 뜻하는 문자가 붙었을 때만 이모지다.
 */
public final class Emoji {

    /** 바로 앞 문자를 이모지로 표시하라는 문자 (예: ❤️의 두 번째 코드포인트). */
    private static final int EMOJI_VARIATION_SELECTOR = 0xFE0F;

    /** 숫자·기호를 키캡 이모지로 만드는 문자 (예: 1⃣의 두 번째 코드포인트). */
    private static final int COMBINING_KEYCAP = 0x20E3;

    private Emoji() {
    }

    /**
     * 이모지가 하나라도 들어 있는지 확인한다.
     *
     * @param text 문자열
     * @return 이모지가 있으면 true
     */
    public static boolean isContainedIn(String text) {
        return text.codePoints().anyMatch(Emoji::isEmoji);
    }

    private static boolean isEmoji(int codePoint) {
        return Character.isEmojiPresentation(codePoint)
                || codePoint == EMOJI_VARIATION_SELECTOR
                || codePoint == COMBINING_KEYCAP
                || isSupplementaryPictograph(codePoint);
    }

    /** 🌶, 🅰처럼 표시 문자가 없어도 그림으로 보이는 문자. 기본 다국어 평면의 ©, ♥ 등은 글자로 본다. */
    private static boolean isSupplementaryPictograph(int codePoint) {
        return Character.isSupplementaryCodePoint(codePoint)
                && (Character.isEmoji(codePoint) || Character.isExtendedPictographic(codePoint));
    }
}
