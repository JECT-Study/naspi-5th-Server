package kr.ject.naspi.common.text;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EmojiTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "😀", "나스피😀", "⭐", "✅",
        "\u2764\uFE0F",                 // 이모지로 표시한 하트
        "1\uFE0F\u20E3", "1\u20E3",     // 키캡 1
        "👍🏽", "🇰🇷", "👨‍👩‍👧",
        "\uD83C\uDF36",                 // 표시 문자 없는 고추
        "\uD83C\uDD70"                  // 표시 문자 없는 A형 버튼
    })
    @DisplayName("그림으로 표시되는 문자는 조합형·국기·키캡까지 이모지로 판별한다")
    void emoji(String text) {
        assertThat(Emoji.isContainedIn(text)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "나스피 2호", "Naspi", "0123456789", "#*!@", "あいう", "漢字", "𠮷",
        "ㅋㅋ", "★", "♥", "©", "™", "→"})
    @DisplayName("숫자와 글자로 표시되는 특수문자는 이모지가 아니다")
    void notEmoji(String text) {
        assertThat(Emoji.isContainedIn(text)).isFalse();
    }
}
