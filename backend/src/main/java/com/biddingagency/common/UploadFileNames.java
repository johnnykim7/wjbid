package com.biddingagency.common;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * 사용자가 올린 파일 이름 다루기. 자료실(CR-196)과 1:1 문의 붙은 파일(CR-202)이 같이 쓴다.
 */
public final class UploadFileNames {

    /** 설정이 비었을 때 받지 않는 확장자. 실행 파일과 브라우저가 열어 스크립트를 돌릴 수 있는 웹페이지 파일 */
    public static final String DEFAULT_BLOCKED_EXTENSIONS =
            "exe,bat,cmd,com,scr,msi,ps1,vbs,js,jar,sh,html,htm,xhtml,svg,php,jsp";

    private static final int MAX_NAME_LENGTH = 255;

    private UploadFileNames() {
    }

    /**
     * 브라우저가 붙여 보낸 경로와 제어 문자를 지운 이름. 남는 것이 없으면 비어 있다.
     * 길면 확장자가 남도록 앞을 자른다.
     */
    public static Optional<String> clean(String original) {
        if (original == null) {
            return Optional.empty();
        }
        String name = original.substring(Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1)
                .replaceAll("\\p{Cntrl}", "")
                .trim();
        if (name.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(name.length() <= MAX_NAME_LENGTH ? name : name.substring(name.length() - MAX_NAME_LENGTH));
    }

    // Windows 는 끝의 점과 공백을 버리고 실행하므로 "a.exe." 도 exe 로 본다
    public static String extensionOf(String fileName) {
        String trimmed = fileName.replaceAll("[. ]+$", "");
        int dot = trimmed.lastIndexOf('.');
        return dot < 0 ? "" : trimmed.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** 쉼표로 나눈 확장자 설정값. 비었으면 DEFAULT_BLOCKED_EXTENSIONS */
    public static List<String> parseExtensions(String value) {
        String source = value == null || value.isBlank() ? DEFAULT_BLOCKED_EXTENSIONS : value;
        return Arrays.stream(source.split(","))
                .map(v -> v.trim().toLowerCase(Locale.ROOT))
                .filter(v -> !v.isEmpty())
                .toList();
    }
}
