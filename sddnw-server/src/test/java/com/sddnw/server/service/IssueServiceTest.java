package com.sddnw.server.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Файлы трекера задач (25.10.2026): вид — по байтам, а не по имени. Ошибка здесь пустила бы на страницу игры чужой
 * HTML под видом снимка экрана.
 */
class IssueServiceTest {

    @Test
    @DisplayName("Картинки и текст узнаются по первым байтам, прочее — и PDF — не принимается")
    void contentTypeByBytes() {
        assertEquals("image/png", IssueService.contentTypeOf(new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10}));
        assertEquals("image/jpeg", IssueService.contentTypeOf(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0}));
        assertEquals("image/gif", IssueService.contentTypeOf("GIF89a".getBytes(StandardCharsets.US_ASCII)));
        assertEquals("image/webp", IssueService.contentTypeOf("RIFF1234WEBPVP8 ".getBytes(StandardCharsets.US_ASCII)));
        assertEquals("text/plain", IssueService.contentTypeOf("%PDF-1.7".getBytes(StandardCharsets.US_ASCII)),
                "PDF без двоичных байтов — всего лишь текст; настоящий PDF с ними не пройдёт вовсе");
        assertNull(IssueService.contentTypeOf(new byte[] {'%', 'P', 'D', 'F', 0, 1}), "PDF не принимается");
        assertEquals("text/plain", IssueService.contentTypeOf("ошибка на 42-м ходу".getBytes(StandardCharsets.UTF_8)));
        assertNull(IssueService.contentTypeOf(new byte[] {'M', 'Z', 0, 1}), "двоичное — не принимается");
        assertNull(IssueService.contentTypeOf(new byte[] {(byte) 0xC3, (byte) 0x28}), "не UTF-8 — не текст");
    }

    @Test
    @DisplayName("Расширение — по настоящему виду файла: исполняемое под видом снимка или текста не скачается")
    void storedNameFollowsType() {
        assertEquals("shot.png", IssueService.storedName("shot.png", "image/png"));
        assertEquals("shot.jpeg", IssueService.storedName("shot.jpeg", "image/jpeg"));
        assertEquals("setup.png", IssueService.storedName("setup.exe", "image/png"));
        assertEquals("run.txt", IssueService.storedName("run.bat", "text/plain"));
        assertEquals("page.txt", IssueService.storedName("page.html", "text/plain"));
        assertEquals("game.log", IssueService.storedName("game.log", "text/plain"));
        assertEquals("noext.txt", IssueService.storedName("noext", "text/plain"));
    }

    @Test
    @DisplayName("Картинка должна раскрываться: заголовок PNG без картинки за ним не принимается")
    void imagesMustDecode() throws Exception {
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image, "png", out);
        assertEquals(Boolean.TRUE, IssueService.readable("image/png", out.toByteArray()));
        byte[] fake = new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, '<', 's', 'c', 'r', 'i', 'p', 't', '>'};
        assertEquals("image/png", IssueService.contentTypeOf(fake));
        assertEquals(Boolean.FALSE, IssueService.readable("image/png", fake));
    }

    @Test
    @DisplayName("Имя файла — без пути и без знаков, ломающих заголовок")
    void cleanName() {
        assertEquals("shot.png", IssueService.cleanName("C:" + '\\' + "Users" + '\\' + "shot.png"));
        assertEquals("a.png", IssueService.cleanName("../../a.png"));
        assertEquals("xy.png", IssueService.cleanName("x\"<y>.png".replace("<", "").replace(">", "")));
        assertEquals("file", IssueService.cleanName("   "));
    }
}
