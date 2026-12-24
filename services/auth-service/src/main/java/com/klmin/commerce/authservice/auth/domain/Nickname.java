package com.klmin.commerce.authservice.auth.domain;

import com.klmin.commerce.authservice.common.error.DomainValidationException;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.random.RandomGenerator;
import java.util.regex.Pattern;

/**
 * 화면에 보일 이름 (ADR 0044 구현 메모). 모든 회원이 가지며 겹쳐도 된다(식별은 userId).
 * 가입할 때는 무작위로 만든다. 아이디·이메일은 본인 확인에 쓰는 값이라 이름으로 내보이지 않는다
 */
public record Nickname(String value) {

    private static final String RULE = "닉네임은 한글·영문·숫자·밑줄 2~20자입니다.";

    /** 공백은 예전 이름에만 있다. 저장된 이름은 그대로 읽고, 새로 정할 때는 {@link #chosen} 이 막는다 */
    private static final Pattern FORMAT = Pattern.compile("[가-힣A-Za-z0-9_ ]{2,20}");

    /** 운영자로 보이는 이름. 밑줄·대소문자로 피해 가지 못하게 지우고 비교한다 */
    private static final List<String> RESERVED = List.of("관리자", "운영자", "orderly");

    // V7__user_nickname.sql 의 기본값에도 같은 낱말이 있다(띄어 쓴다). 여기를 바꿔도 머지된 마이그레이션은 고치지 않는다
    private static final List<String> ADJECTIVES = List.of(
            "느긋한", "다정한", "씩씩한", "반가운", "상냥한", "포근한", "따뜻한", "산뜻한", "싱그러운", "명랑한", "즐거운", "유쾌한", "행복한", "용감한", "든든한",
            "차분한", "부지런한", "슬기로운", "지혜로운", "영리한", "재빠른", "활기찬", "반짝이는", "빛나는", "푸른", "맑은", "고요한", "너그러운", "꼼꼼한", "신나는");
    private static final List<String> ANIMALS = List.of(
            "고래", "돌고래", "수달", "해달", "펭귄", "사슴", "토끼", "판다", "코알라", "기린", "코끼리", "호랑이", "사자", "표범", "치타", "캥거루", "알파카",
            "고양이", "거북이", "부엉이", "참새", "제비", "두루미", "앵무새", "공작", "독수리", "카피바라", "고슴도치", "물개", "너구리");

    public Nickname {
        if (value == null || !FORMAT.matcher(value).matches()) {
            throw new DomainValidationException(RULE);
        }
    }

    /** 예: {@code 느긋한고래4821} */
    public static Nickname random(RandomGenerator random) {
        return new Nickname(
                "%s%s%04d".formatted(pick(ADJECTIVES, random), pick(ANIMALS, random), random.nextInt(10_000)));
    }

    /** 회원이 직접 정한 이름. 앞뒤 공백은 지우고, 가운데 공백은 받지 않는다 */
    public static Nickname chosen(String raw) {
        // macOS 는 한글을 자모로 풀어 보내기도 한다(NFD)
        String value = raw == null
                ? ""
                : Normalizer.normalize(raw, Normalizer.Form.NFC).strip();
        if (value.contains(" ")) {
            throw new DomainValidationException(RULE);
        }
        String compact = value.replace("_", "").toLowerCase(Locale.ROOT);
        if (RESERVED.stream().anyMatch(compact::contains)) {
            throw new DomainValidationException("사용할 수 없는 닉네임입니다.");
        }
        return new Nickname(value);
    }

    private static String pick(List<String> words, RandomGenerator random) {
        return words.get(random.nextInt(words.size()));
    }
}
