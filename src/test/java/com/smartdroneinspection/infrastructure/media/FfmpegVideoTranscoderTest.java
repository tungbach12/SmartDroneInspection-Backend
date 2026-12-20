package com.smartdroneinspection.infrastructure.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.smartdroneinspection.inspections.spi.VideoTranscodePort;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;

class FfmpegVideoTranscoderTest {

  @TempDir Path tempDir;

  private final FfmpegVideoTranscoder adapter =
      new FfmpegVideoTranscoder(
          new MediaProcessingProperties("ffmpeg", "ffprobe", Duration.ofMinutes(2), 1, true),
          new ObjectMapper());

  @Test
  void remuxesLowBitrateH264AndAacWithFaststartAndCreatesPoster() throws Exception {
    Path input = tempDir.resolve("demo.mp4");
    run(
        "ffmpeg",
        "-v",
        "error",
        "-f",
        "lavfi",
        "-i",
        "testsrc2=size=640x360:duration=1:rate=15",
        "-f",
        "lavfi",
        "-i",
        "sine=duration=1",
        "-c:v",
        "libx264",
        "-pix_fmt",
        "yuv420p",
        "-c:a",
        "aac",
        input.toString());
    var result = adapter.transcodeTo1080pFaststart(input, tempDir.resolve("demo"));
    Path output = result.processedVideoFile();
    assertThat(streamHash(output)).isEqualTo(streamHash(input));
    assertThat(result.posterSizeBytes()).isPositive();
    assertThat(result.processedSizeBytes()).isEqualTo(Files.size(output));
    String mp4 = Files.readString(output, java.nio.charset.StandardCharsets.ISO_8859_1);
    assertThat(mp4.indexOf("moov")).isNotNegative().isLessThan(mp4.indexOf("mdat"));
  }

  @Test
  void encodesIncompatibleLowBitrateVideoEvenIfItGrows() throws Exception {
    Path input = tempDir.resolve("legacy.mp4");
    run(
        "ffmpeg",
        "-v",
        "error",
        "-f",
        "lavfi",
        "-i",
        "color=size=320x180:duration=1",
        "-c:v",
        "mpeg4",
        input.toString());
    var result = adapter.transcodeTo1080pFaststart(input, tempDir.resolve("converted"));
    assertThat(
            run(
                "ffprobe",
                "-v",
                "error",
                "-show_entries",
                "stream=codec_name",
                "-of",
                "csv=p=0",
                result.processedVideoFile().toString()))
        .isEqualTo("h264");
  }

  @Test
  void convertsNonAacAudioEvenWhenVideoIsCompatible() throws Exception {
    Path input = tempDir.resolve("alac-audio.mp4");
    run(
        "ffmpeg",
        "-v",
        "error",
        "-f",
        "lavfi",
        "-i",
        "color=size=320x180:duration=1",
        "-f",
        "lavfi",
        "-i",
        "sine=duration=1",
        "-c:v",
        "libx264",
        "-c:a",
        "alac",
        input.toString());
    var result = adapter.transcodeTo1080pFaststart(input, tempDir.resolve("aac"));
    assertThat(
            run(
                "ffprobe",
                "-v",
                "error",
                "-select_streams",
                "a:0",
                "-show_entries",
                "stream=codec_name",
                "-of",
                "csv=p=0",
                result.processedVideoFile().toString()))
        .isEqualTo("aac");
  }

  @Test
  void encodesHighBitrateVideoButKeepsCompatibleStreamsWhenEncodingWouldIncreaseSize()
      throws Exception {
    Path input = tempDir.resolve("high.mp4");
    run(
        "ffmpeg",
        "-v",
        "error",
        "-f",
        "lavfi",
        "-i",
        "testsrc2=size=1280x720:duration=1:rate=30",
        "-c:v",
        "libx264",
        "-preset",
        "veryfast",
        "-crf",
        "16",
        input.toString());
    assertThat(Files.size(input)).isGreaterThan(510000);
    var smaller = adapter.transcodeTo1080pFaststart(input, tempDir.resolve("smaller"));
    assertThat(smaller.processedSizeBytes()).isLessThan(Files.size(input));
    assertThat(streamHash(smaller.processedVideoFile())).isNotEqualTo(streamHash(input));

    var fallback =
        adapter.transcode(
            input,
            tempDir.resolve("fallback"),
            new VideoTranscodePort.VideoTranscodeOptions(
                true, 1920, 1080, 12, "ultrafast", 128, 480, 80));
    assertThat(streamHash(fallback.processedVideoFile())).isEqualTo(streamHash(input));
    assertThat(fallback.processedSizeBytes()).isLessThanOrEqualTo(Files.size(input));
    assertThat(fallback.posterSizeBytes()).isPositive();
  }

  private String streamHash(Path file) throws Exception {
    return run(
        "ffmpeg",
        "-v",
        "error",
        "-i",
        file.toString(),
        "-map",
        "0",
        "-c",
        "copy",
        "-f",
        "streamhash",
        "-");
  }

  private String run(String... command) throws Exception {
    Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
    String output =
        new String(
            process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    assertThat(process.waitFor()).as(output).isZero();
    return output.trim();
  }

  @Test
  void transcodesOversizedSyntheticVideoTo1080pFaststartAndPoster() throws Exception {
    Path rawVideo = tempDir.resolve("input-4k-ish.mp4");
    Process generate =
        new ProcessBuilder(
                List.of(
                    "ffmpeg",
                    "-hide_banner",
                    "-loglevel",
                    "error",
                    "-y",
                    "-f",
                    "lavfi",
                    "-i",
                    "testsrc=duration=2:size=2560x1440:rate=10",
                    "-f",
                    "lavfi",
                    "-i",
                    "sine=frequency=440:duration=2",
                    "-c:v",
                    "libx264",
                    "-preset",
                    "ultrafast",
                    "-pix_fmt",
                    "yuv420p",
                    "-c:a",
                    "aac",
                    rawVideo.toAbsolutePath().toString()))
            .start();
    assertThat(generate.waitFor()).isZero();

    FfmpegVideoTranscoder transcoder =
        new FfmpegVideoTranscoder(
            new MediaProcessingProperties("ffmpeg", "ffprobe", Duration.ofMinutes(2), 1, true),
            new ObjectMapper());

    Path workDir = tempDir.resolve("out");
    VideoTranscodePort.TranscodeResult result =
        transcoder.transcodeTo1080pFaststart(rawVideo, workDir);

    assertThat(result.processedContentType()).isEqualTo("video/mp4");
    assertThat(result.posterContentType()).isEqualTo("image/jpeg");
    assertThat(result.width()).isLessThanOrEqualTo(1920);
    assertThat(result.height()).isLessThanOrEqualTo(1080);
    assertThat(result.durationSeconds()).isGreaterThan(1.0);
    assertThat(Files.size(result.processedVideoFile())).isEqualTo(result.processedSizeBytes());
    assertThat(Files.size(result.posterFile())).isEqualTo(result.posterSizeBytes());

    BufferedImage poster = ImageIO.read(result.posterFile().toFile());
    assertThat(poster).isNotNull();
    assertThat(Math.max(poster.getWidth(), poster.getHeight())).isLessThanOrEqualTo(480);
  }

  @Test
  void throwsIoExceptionOnCorruptVideoInput() throws Exception {
    Path corrupt = tempDir.resolve("corrupt.mp4");
    Files.writeString(corrupt, "not a real mp4 container");
    FfmpegVideoTranscoder transcoder =
        new FfmpegVideoTranscoder(
            new MediaProcessingProperties("ffmpeg", "ffprobe", Duration.ofSeconds(30), 1, true),
            new ObjectMapper());

    assertThatThrownBy(() -> transcoder.transcodeTo1080pFaststart(corrupt, tempDir.resolve("work")))
        .isInstanceOf(IOException.class);
  }

  @Test
  void samplesFramesAtRequestedIntervalAndExtractsSingleFrame() throws Exception {
    Path rawVideo = tempDir.resolve("orbit-sample.mp4");
    Process generate =
        new ProcessBuilder(
                List.of(
                    "ffmpeg",
                    "-hide_banner",
                    "-loglevel",
                    "error",
                    "-y",
                    "-f",
                    "lavfi",
                    "-i",
                    "testsrc=duration=3:size=640x360:rate=10",
                    "-c:v",
                    "libx264",
                    "-preset",
                    "ultrafast",
                    "-pix_fmt",
                    "yuv420p",
                    rawVideo.toAbsolutePath().toString()))
            .start();
    assertThat(generate.waitFor()).isZero();

    FfmpegVideoTranscoder transcoder =
        new FfmpegVideoTranscoder(
            new MediaProcessingProperties("ffmpeg", "ffprobe", Duration.ofMinutes(2), 1, true),
            new ObjectMapper());

    List<VideoTranscodePort.SampledFrame> sampled =
        transcoder.sampleFrames(rawVideo, tempDir.resolve("sample-work"), 1.0, 10);
    assertThat(sampled).hasSizeGreaterThanOrEqualTo(3);
    assertThat(sampled.get(0).timestampSeconds()).isEqualTo(0.0);
    assertThat(sampled.get(1).timestampSeconds()).isEqualTo(1.0);
    assertThat(Files.size(sampled.get(0).imageFile())).isGreaterThan(0);

    byte[] extracted =
        transcoder.extractFrameAtTimestamp(rawVideo, 1.5, tempDir.resolve("extract-work"));
    assertThat(extracted.length).isGreaterThan(100);
    BufferedImage image = ImageIO.read(new java.io.ByteArrayInputStream(extracted));
    assertThat(image).isNotNull();
    assertThat(image.getWidth()).isEqualTo(640);
    assertThat(image.getHeight()).isEqualTo(360);
  }

  @Test
  void respectsCustomVideoTranscodeOptionsAndCopyModeWhenDisabled() throws Exception {
    Path rawVideo = tempDir.resolve("input-1440p.mp4");
    Process generate =
        new ProcessBuilder(
                List.of(
                    "ffmpeg",
                    "-hide_banner",
                    "-loglevel",
                    "error",
                    "-y",
                    "-f",
                    "lavfi",
                    "-i",
                    "testsrc=duration=2:size=2560x1440:rate=10",
                    "-c:v",
                    "libx264",
                    "-preset",
                    "ultrafast",
                    "-pix_fmt",
                    "yuv420p",
                    rawVideo.toAbsolutePath().toString()))
            .start();
    assertThat(generate.waitFor()).isZero();

    FfmpegVideoTranscoder transcoder =
        new FfmpegVideoTranscoder(
            new MediaProcessingProperties("ffmpeg", "ffprobe", Duration.ofMinutes(2), 1, true),
            new ObjectMapper());

    VideoTranscodePort.TranscodeResult scaled720p =
        transcoder.transcode(
            rawVideo,
            tempDir.resolve("out-720p"),
            new VideoTranscodePort.VideoTranscodeOptions(
                true, 1280, 720, 28, "ultrafast", 96, 320, 75));
    assertThat(scaled720p.width()).isEqualTo(1280);
    assertThat(scaled720p.height()).isEqualTo(720);
    BufferedImage smallPoster = ImageIO.read(scaled720p.posterFile().toFile());
    assertThat(Math.max(smallPoster.getWidth(), smallPoster.getHeight())).isLessThanOrEqualTo(320);

    VideoTranscodePort.TranscodeResult copyPassthrough =
        transcoder.transcode(
            rawVideo,
            tempDir.resolve("out-copy"),
            new VideoTranscodePort.VideoTranscodeOptions(
                false, 1280, 720, 28, "ultrafast", 96, 480, 80));
    assertThat(copyPassthrough.width()).isEqualTo(2560);
    assertThat(copyPassthrough.height()).isEqualTo(1440);
    assertThat(Files.size(copyPassthrough.posterFile())).isGreaterThan(0);
  }
}
