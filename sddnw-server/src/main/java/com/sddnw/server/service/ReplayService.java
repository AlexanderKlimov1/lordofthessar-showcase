package com.sddnw.server.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sddnw.server.domain.entity.GameEntity;
import com.sddnw.server.domain.entity.PlayerEntity;
import com.sddnw.server.domain.entity.PlayerLogEntity;
import com.sddnw.server.domain.save.GameSnapshot;
import com.sddnw.server.dto.ReplayImportDto;
import com.sddnw.server.repository.PlayerLogRepository;
import com.sddnw.server.repository.PlayerRepository;
import com.sddnw.server.web.error.ConflictException;
import com.sddnw.server.web.error.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Реплей партии — файл на ЛОКАЛЬНУЮ машину и обратно (п. 10, 21.12.2026, требование хозяина
 * проекта).
 * <p>
 * Снапшоки ходов снимает автосейв ({@code GameSaveService.writeReplayTurn}): слепок каждого
 * хода — файлом на диске, и партия поднимается с любого хода тем же движком, что грузит
 * сохранения. <b>Журнал — неотъемлемая часть реплея:</b> он лежит в файле рядом со снапшоками,
 * и в поднятой партии история ходов читается сценой «Журнал».
 * <p>
 * Файл — ZIP: {@code meta.json} (формат, название, ходы), снапшоки {@code turn-NNNNNN.json.gz}
 * и журнал {@code log.jsonl} — построчно, игроками по СЛОТАМ: в поднятой партии идентификаторы
 * новые, слоты — те же, и журнал сопоставляется игрокам по ним.
 * <p>
 * Импортированный файл хранится на сервере ({@code imported}) до выбора хода и чистится
 * через 3 дня — тем же сроком, что и журналы.
 */
@Service
public class ReplayService {

    /** Формат файла реплея — узнаётся при подъёме, чужой файл не годится (как у сейва). */
    public static final String FILE_FORMAT = "lord-of-thessar-replay";
    public static final int FILE_VERSION = 1;

    private static final String META_ENTRY = "meta.json";
    private static final String LOG_ENTRY = "log.jsonl";
    private static final Pattern TURN_ENTRY = Pattern.compile("turn-(\\d{6})\\.json\\.gz");

    private static final Logger log = LoggerFactory.getLogger(ReplayService.class);

    @Value("${sddnw.replay.dir:data/replays}")
    private String replayDir;

    private final GameSaveService gameSaveService;
    private final PlayerLogRepository playerLogRepository;
    private final PlayerRepository playerRepository;
    private final ObjectMapper objectMapper;

    public ReplayService(GameSaveService gameSaveService, PlayerLogRepository playerLogRepository,
                         PlayerRepository playerRepository, ObjectMapper objectMapper) {
        this.gameSaveService = gameSaveService;
        this.playerLogRepository = playerLogRepository;
        this.playerRepository = playerRepository;
        this.objectMapper = objectMapper;
    }

    /** Ходы реплея партии — снапшоки на диске. Пусто — реплея ещё нет. */
    public List<Integer> turns(UUID gameId) {
        return gameSaveService.replayTurns(gameId);
    }

    /** Файл реплея: ZIP со снапшоками ходов и журналом (п. 10). */
    public byte[] exportFile(GameEntity game) throws IOException {
        List<Integer> turns = gameSaveService.replayTurns(game.getId());
        if (turns.isEmpty()) {
            throw new NotFoundException("replay.missing");
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(buffer, StandardCharsets.UTF_8)) {
            ObjectNode meta = objectMapper.createObjectNode();
            meta.put("format", FILE_FORMAT);
            meta.put("version", FILE_VERSION);
            meta.put("name", game.getName());
            meta.put("turn", turns.get(turns.size() - 1));
            meta.set("turns", objectMapper.valueToTree(turns));
            entry(zip, META_ENTRY, objectMapper.writeValueAsBytes(meta));
            for (Integer turn : turns) {
                // Запись несёт те же СЖАТЫЕ байты, что и файл на диске: подъём читает их
                // тем же ганзипом, а ZIP не пережимает запись второй раз зря.
                byte[] snapshot = gameSaveService.replaySnapshotBytes(game.getId(), turn);
                if (snapshot != null) {
                    entry(zip, "turn-%06d.json.gz".formatted(turn), snapshot);
                }
            }
            /*
              Журнал — строками по ходам и событиям, игроки по СЛОТАМ: в поднятой партии
              идентификаторы новые, а слоты те же, — журнал сопоставляется по ним. Ссылки
              на системы и планеты в файле не сохраняются: в поднятой партии они другие, а
              истории достаточно текста и вида события.
            */
            Map<UUID, Integer> slots = slotsOf(game.getId());
            StringBuilder logLines = new StringBuilder();
            for (PlayerLogEntity row : playerLogRepository.findByGameIdOrderByTurnAscSeqAsc(game.getId())) {
                ObjectNode line = objectMapper.createObjectNode();
                line.put("slot", slots.getOrDefault(row.getPlayerId(), -1));
                line.put("turn", row.getTurn());
                line.put("seq", row.getSeq());
                line.put("code", row.getCode());
                line.put("key", row.getMsgKey());
                line.set("args", row.getArgs() == null
                        ? objectMapper.valueToTree(List.of())
                        : objectMapper.readTree(row.getArgs()));
                logLines.append(objectMapper.writeValueAsString(line)).append('\n');
            }
            entry(zip, LOG_ENTRY, logLines.toString().getBytes(StandardCharsets.UTF_8));
        }
        log.info("Собран файл реплея партии {}: ходов {}", game.getName(), turns.size());
        return buffer.toByteArray();
    }

    /** Игрок партии — слотом: слепок ссылается слотами, и файл журнала делает то же. */
    private Map<UUID, Integer> slotsOf(UUID gameId) {
        List<PlayerEntity> players = playerRepository.findEmpiresByGameIdOrderBySlotAsc(gameId);
        Map<UUID, Integer> slots = new HashMap<>();
        for (int slot = 0; slot < players.size(); slot += 1) {
            slots.put(players.get(slot).getId(), slot);
        }
        return slots;
    }

    private void entry(ZipOutputStream zip, String name, byte[] content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content);
        zip.closeEntry();
    }

    /** Импорт файла реплея: он хранится на сервере до выбора хода, в ответе — название и ходы. */
    public ReplayImportDto importFile(byte[] zipBytes) throws IOException {
        Imported meta = metaOf(zipBytes);
        UUID id = UUID.randomUUID();
        Files.createDirectories(importedDir());
        Files.write(importedFile(id), zipBytes);
        log.info("Принят файл реплея {}: {} ходов", meta.name(), meta.turns().size());
        return new ReplayImportDto(id, meta.name(), meta.turns());
    }

    /** Мета импортированного реплея — список ходов для выбора точки подъёма. */
    public ReplayImportDto meta(UUID replayId) throws IOException {
        Imported meta = metaOf(readImported(replayId));
        return new ReplayImportDto(replayId, meta.name(), meta.turns());
    }

    /** Импортированные файлы — свежими вперёд: окно выбора показывает последние. */
    public List<ReplayImportDto> imported() throws IOException {
        List<ReplayImportDto> out = new ArrayList<>();
        if (!Files.isDirectory(importedDir())) {
            return out;
        }
        try (Stream<Path> files = Files.list(importedDir())) {
            List<Path> recent = files.filter(Files::isRegularFile)
                    .sorted(java.util.Comparator.comparing((Path path) -> {
                        try {
                            return Files.getLastModifiedTime(path).toInstant();
                        } catch (IOException ignored) {
                            return Instant.EPOCH;
                        }
                    }).reversed())
                    .limit(10)
                    .toList();
            for (Path file : recent) {
                try {
                    UUID id = UUID.fromString(file.getFileName().toString().replace(".zip", ""));
                    out.add(meta(id));
                } catch (IllegalArgumentException ignored) {
                    // Чужой файл в папке — не реплей, пропускаем молча.
                }
            }
        }
        return out;
    }

    /**
     * Партия из реплея с выбранного хода (п. 10): слепок хода поднимается новой партией —
     * тем же движком, что грузит сохранения, — и журнал партии до этого хода возвращается
     * в неё: события читаются сценой «Журнал» по новым идентификаторам игроков.
     */
    @Transactional
    public GameEntity restore(UUID replayId, Integer turn, UUID accountId) throws IOException {
        byte[] zipBytes = readImported(replayId);
        String snapshotJson = snapshotOf(zipBytes, turn);
        GameSnapshot snapshot = objectMapper.readValue(snapshotJson, GameSnapshot.class);
        GameEntity game = gameSaveService.restoreSnapshot(snapshot, accountId);
        restoreLog(zipBytes, game, turn);
        log.info("Поднят реплей {}: партия {} продолжается с хода {}",
                replayId, game.getName(), game.getTurn());
        return game;
    }

    /** Чтение импортированного файла — тем же списком ходов для окна выбора. */
    private byte[] readImported(UUID replayId) throws IOException {
        Path file = importedFile(replayId);
        if (!Files.isRegularFile(file)) {
            throw new NotFoundException("replay.fileNotFound");
        }
        return Files.readAllBytes(file);
    }

    private Path importedDir() {
        return Paths.get(replayDir, "imported");
    }

    private Path importedFile(UUID replayId) {
        return importedDir().resolve(replayId + ".zip");
    }

    /** Мета файла: формат проверяется, ходы берутся из самих снапшоков — это истина файла. */
    private Imported metaOf(byte[] zipBytes) throws IOException {
        String name = null;
        List<Integer> turns = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(zipBytes), StandardCharsets.UTF_8)) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (META_ENTRY.equals(entry.getName())) {
                    JsonNode meta = objectMapper.readTree(zip.readAllBytes());
                    if (!FILE_FORMAT.equals(meta.path("format").asText())) {
                        throw new NotFoundException("replay.format");
                    }
                    name = meta.path("name").asText(meta.path("format").asText());
                }
                Matcher turn = TURN_ENTRY.matcher(entry.getName());
                if (turn.matches()) {
                    turns.add(Integer.parseInt(turn.group(1)));
                }
            }
        }
        if (name == null || turns.isEmpty()) {
            throw new NotFoundException("replay.format");
        }
        turns.sort(Integer::compareTo);
        return new Imported(name, turns);
    }

    /** Снапшок хода из файла — сжатым JSON; нет такого хода — отказ «хода в файле нет». */
    private String snapshotOf(byte[] zipBytes, Integer turn) throws IOException {
        String wanted = "turn-%06d.json.gz".formatted(turn);
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(zipBytes), StandardCharsets.UTF_8)) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (wanted.equals(entry.getName())) {
                    return new String(new java.util.zip.GZIPInputStream(
                            new ByteArrayInputStream(zip.readAllBytes()), 64 * 1024)
                            .readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        throw new NotFoundException("replay.turn", turn);
    }

    /**
     * Журнал в поднятую партию: строки файла ложатся с новыми идентификаторами — игрок по
     * слоту, — и только ходы ДО точки подъёма: последующих в новой ветке партии не случится.
     */
    private void restoreLog(byte[] zipBytes, GameEntity game, Integer turn) throws IOException {
        String logLines = textOf(zipBytes, LOG_ENTRY);
        if (logLines == null || logLines.isBlank()) {
            return;
        }
        Map<Integer, UUID> players = new HashMap<>();
        for (PlayerEntity player : playerRepository.findEmpiresByGameIdOrderBySlotAsc(game.getId())) {
            players.put(player.getSlot(), player.getId());
        }
        List<PlayerLogEntity> rows = new ArrayList<>();
        for (String line : logLines.split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            JsonNode row = objectMapper.readTree(line);
            if (row.path("turn").asInt() > turn) {
                continue;
            }
            UUID playerId = players.get(row.path("slot").asInt(-1));
            if (playerId == null) {
                continue;
            }
            PlayerLogEntity entry = new PlayerLogEntity();
            entry.setGameId(game.getId());
            entry.setPlayerId(playerId);
            entry.setTurn(row.path("turn").asInt());
            entry.setSeq(row.path("seq").asInt());
            entry.setCode(row.path("code").asText());
            entry.setMsgKey(row.path("key").asText());
            JsonNode args = row.path("args");
            entry.setArgs(args.isArray() && !args.isEmpty() ? objectMapper.writeValueAsString(args) : null);
            rows.add(entry);
        }
        if (!rows.isEmpty()) {
            playerLogRepository.saveAll(rows);
        }
    }

    /** Текстовая запись файла — журнал; пусто, если записи нет. */
    private String textOf(byte[] zipBytes, String name) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(zipBytes), StandardCharsets.UTF_8)) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (name.equals(entry.getName())) {
                    return new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        return null;
    }

    /** Уборка импортированных файлов — тем же сроком, что и журнал партии (п. 10). */
    public void purgeImported(Instant cutoff) {
        if (!Files.isDirectory(importedDir())) {
            return;
        }
        try (Stream<Path> files = Files.list(importedDir())) {
            files.filter(Files::isRegularFile).forEach(file -> {
                try {
                    if (Files.getLastModifiedTime(file).toInstant().isBefore(cutoff)
                            && Files.deleteIfExists(file)) {
                        log.info("Убран импортированный реплей {}", file.getFileName());
                    }
                } catch (IOException ignored) {
                    // Файл занят — уберётся следующим проходом уборки.
                }
            });
        } catch (IOException failure) {
            log.debug("Папку импортированных реплеев не обойти: {}", failure.toString());
        }
    }

    /** Мета импортированного файла: название и ходы со снапшоками. */
    private record Imported(String name, List<Integer> turns) {
    }
}
