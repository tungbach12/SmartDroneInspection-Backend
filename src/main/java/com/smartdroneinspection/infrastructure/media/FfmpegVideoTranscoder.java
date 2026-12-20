package com.smartdroneinspection.infrastructure.media;

import com.smartdroneinspection.inspections.spi.VideoTranscodePort;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * FFmpeg-backed {@link VideoTranscodePort} adapter. Uses argument arrays with {@link
 * ProcessBuilder} (no shell interpolation), bounded timeouts, and explicit output validation.
 */
public class FfmpegVideoTranscoder implements VideoTranscodePort {

  private static final long COPY_MAX_VIDEO_BITS_PER_SECOND = 4_000_000L;

  private final MediaProcessingProperties properties;
  private final ObjectMapper objectMapper;

  public FfmpegVideoTranscoder(MediaProcessingProperties properties, ObjectMapper objectMapper) {
    this.properties = properties;
    this.objectMapper = objectMapper;
  }

  @Override
  public TranscodeResult transcodeTo1080pFaststart(Path rawVideoFile, Path workDirectory)
      throws IOException {
    return transcode(rawVideoFile, workDirectory, VideoTranscodeOptions.defaults());
  }

  @Override
  public TranscodeResult transcode(
      Path rawVideoFile, Path workDirectory, VideoTranscodeOptions options) throws IOException {
    if (!Files.isRegularFile(rawVideoFile) || Files.size(rawVideoFile) <= 0) {
      throw new IOException("Raw video source file is missing or empty");
    }
    Files.createDirectories(workDirectory);

    VideoTranscodeOptions effective = options != null ? options : VideoTranscodeOptions.defaults();
    Path processedFile = workDirectory.resolve("processed.mp4");
    Path posterFile = workDirectory.resolve("poster.jpg");

    boolean encode = effective.compressionEnabled();
    boolean compatible = false;
    if (encode) {
      VideoProbe source = probeVideo(rawVideoFile);
      compatible = source.canRemux(effective);
      encode = !compatible || !source.lowBitrate();
    }

    if (encode) {
      String scaleFilter =
          "scale='min("
              + effective.maxWidth()
              + ",iw)':'min("
              + effective.maxHeight()
              + ",ih)':force_original_aspect_ratio=decrease,scale=trunc(iw/2)*2:trunc(ih/2)*2";
      runCommand(
          List.of(
              properties.ffmpegBinary(),
              "-hide_banner",
              "-loglevel",
              "error",
              "-y",
              "-i",
              rawVideoFile.toAbsolutePath().toString(),
              "-vf",
              scaleFilter,
              "-c:v",
              "libx264",
              "-preset",
              effective.preset(),
              "-crf",
              String.valueOf(effective.crf()),
              "-pix_fmt",
              "yuv420p",
              "-movflags",
              "+faststart",
              "-c:a",
              "aac",
              "-b:a",
              effective.audioBitrateKbps() + "k",
              "-map",
              "0:v:0",
              "-map",
              "0:a?",
              processedFile.toAbsolutePath().toString()),
          properties.commandTimeout());
    }

    // CRF targets quality, so an already efficient input can grow after encoding.
    if (!encode || (compatible && Files.size(processedFile) > Files.size(rawVideoFile))) {
      Path remuxed = encode ? workDirectory.resolve("remuxed.mp4") : processedFile;
      runCommand(
          List.of(
              properties.ffmpegBinary(),
              "-hide_banner",
              "-loglevel",
              "error",
              "-y",
              "-i",
              rawVideoFile.toAbsolutePath().toString(),
              "-c",
              "copy",
              "-movflags",
              "+faststart",
              "-map",
              "0:v:0",
              "-map",
              "0:a?",
              remuxed.toAbsolutePath().toString()),
          properties.commandTimeout());
      if (encode && Files.size(remuxed) > 0 && Files.size(remuxed) < Files.size(processedFile)) {
        processedFile = remuxed;
      }
    }

    if (!Files.isRegularFile(processedFile) || Files.size(processedFile) <= 0) {
      throw new IOException("FFmpeg did not produce a valid processed MP4 file");
    }

    VideoProbe metadata = probeVideo(processedFile);

    int posterEdge = Math.max(160, effective.posterMaxLongEdge());
    String posterScale =
        "scale='min("
            + posterEdge
            + ",iw)':'min("
            + posterEdge
            + ",ih)':force_original_aspect_ratio=decrease";
    String posterQv = String.valueOf(toFfmpegJpegQScale(effective.posterJpegQualityPct()));

    // Extract poster near 1 second, falling back to the first frame for short clips.
    String seekTimestamp = metadata.durationSeconds() >= 1.5 ? "00:00:01" : "00:00:00";
    runCommand(
        List.of(
            properties.ffmpegBinary(),
            "-hide_banner",
            "-loglevel",
            "error",
            "-y",
            "-ss",
            seekTimestamp,
            "-i",
            processedFile.toAbsolutePath().toString(),
            "-frames:v",
            "1",
            "-vf",
            posterScale,
            "-q:v",
            posterQv,
            posterFile.toAbsolutePath().toString()),
        Duration.ofMinutes(2));

    if (!Files.isRegularFile(posterFile) || Files.size(posterFile) <= 0) {
      // Fallback to frame 0 if seek missed a valid frame.
      runCommand(
          List.of(
              properties.ffmpegBinary(),
              "-hide_banner",
              "-loglevel",
              "error",
              "-y",
              "-i",
              processedFile.toAbsolutePath().toString(),
              "-frames:v",
              "1",
              "-vf",
              posterScale,
              "-q:v",
              posterQv,
              posterFile.toAbsolutePath().toString()),
          Duration.ofMinutes(2));
    }

    if (!Files.isRegularFile(posterFile) || Files.size(posterFile) <= 0) {
      throw new IOException("FFmpeg did not produce a valid video poster image");
    }

    return new TranscodeResult(
        processedFile,
        "video/mp4",
        Files.size(processedFile),
        posterFile,
        "image/jpeg",
        Files.size(posterFile),
        metadata.width(),
        metadata.height(),
        metadata.durationSeconds());
  }

  private static int toFfmpegJpegQScale(int qualityPct) {
    int bounded = Math.max(40, Math.min(95, qualityPct));
    return Math.max(2, Math.min(15, Math.round(2.0f + ((95 - bounded) * 10.0f) / 55.0f)));
  }

  @Override
  public List<SampledFrame> sampleFrames(
      Path videoFile, Path workDirectory, double intervalSeconds, int maxFrames)
      throws IOException {
    if (!Files.isRegularFile(videoFile) || Files.size(videoFile) <= 0) {
      throw new IOException("Video file is missing or empty");
    }
    Files.createDirectories(workDirectory);

    VideoProbe metadata = probeVideo(videoFile);
    double duration = Math.max(0.0, metadata.durationSeconds());
    double step = Math.max(0.5, intervalSeconds);
    int cap = Math.max(1, Math.min(maxFrames, 60));

    List<Double> timestamps = new ArrayList<>();
    if (duration <= 0.1) {
      timestamps.add(0.0);
    } else {
      double estimatedCount = Math.floor(duration / step) + 1.0;
      double actualStep = estimatedCount > cap ? duration / cap : step;
      for (int i = 0; i < cap; i++) {
        double ts = Math.round(i * actualStep * 100.0) / 100.0;
        if (ts >= duration - 0.05) {
          break;
        }
        timestamps.add(ts);
      }
      if (timestamps.isEmpty()) {
        timestamps.add(0.0);
      }
    }

    List<SampledFrame> sampled = new ArrayList<>();
    for (int i = 0; i < timestamps.size(); i++) {
      double ts = timestamps.get(i);
      Path outFile = workDirectory.resolve(String.format(Locale.ROOT, "scan_%04d.jpg", i));
      extractSingleFrame(
          videoFile,
          ts,
          outFile,
          "scale='min(1280,iw)':'min(720,ih)':force_original_aspect_ratio=decrease",
          "3");
      if (Files.isRegularFile(outFile) && Files.size(outFile) > 0) {
        sampled.add(new SampledFrame(ts, outFile));
      }
    }
    return sampled;
  }

  @Override
  public byte[] extractFrameAtTimestamp(Path videoFile, double timestampSeconds, Path workDirectory)
      throws IOException {
    if (!Files.isRegularFile(videoFile) || Files.size(videoFile) <= 0) {
      throw new IOException("Video file is missing or empty");
    }
    Files.createDirectories(workDirectory);
    double safeTs = Math.max(0.0, timestampSeconds);
    Path outFile = workDirectory.resolve("keyframe_" + System.nanoTime() + ".jpg");
    extractSingleFrame(videoFile, safeTs, outFile, null, "2");
    if (!Files.isRegularFile(outFile) || Files.size(outFile) <= 0) {
      throw new IOException("FFmpeg failed to extract frame at timestamp " + safeTs);
    }
    return Files.readAllBytes(outFile);
  }

  private void extractSingleFrame(
      Path videoFile, double timestampSeconds, Path outFile, String scaleFilter, String quality)
      throws IOException {
    List<String> cmd = new ArrayList<>();
    cmd.add(properties.ffmpegBinary());
    cmd.add("-hide_banner");
    cmd.add("-loglevel");
    cmd.add("error");
    cmd.add("-y");
    cmd.add("-ss");
    cmd.add(String.format(Locale.ROOT, "%.3f", timestampSeconds));
    cmd.add("-i");
    cmd.add(videoFile.toAbsolutePath().toString());
    cmd.add("-frames:v");
    cmd.add("1");
    if (scaleFilter != null && !scaleFilter.isBlank()) {
      cmd.add("-vf");
      cmd.add(scaleFilter);
    }
    cmd.add("-q:v");
    cmd.add(quality);
    cmd.add(outFile.toAbsolutePath().toString());
    runCommand(cmd, Duration.ofSeconds(30));
  }

  private VideoProbe probeVideo(Path videoFile) throws IOException {
    String json =
        runCommand(
            List.of(
                properties.ffprobeBinary(),
                "-v",
                "error",
                "-show_entries",
                "stream=codec_type,codec_name,width,height,pix_fmt,bit_rate"
                    + ":stream_disposition=attached_pic:stream_side_data=rotation:format=duration",
                "-of",
                "json",
                videoFile.toAbsolutePath().toString()),
            Duration.ofMinutes(1));
    try {
      JsonNode root = objectMapper.readTree(json);
      JsonNode video = null;
      boolean aacOnly = true;
      for (JsonNode stream : root.path("streams")) {
        String type = stream.path("codec_type").asString("");
        if ("video".equals(type) && video == null) {
          video = stream;
        } else if ("audio".equals(type)) {
          aacOnly &= "aac".equals(stream.path("codec_name").asString(""));
        }
      }
      if (video == null) {
        throw new IOException("File contains no video stream");
      }
      int width = video.path("width").asInt(0);
      int height = video.path("height").asInt(0);
      if (width <= 0 || height <= 0) {
        throw new IOException("Video has invalid dimensions");
      }
      boolean copyable =
          aacOnly
              && "h264".equals(video.path("codec_name").asString(""))
              && "yuv420p".equals(video.path("pix_fmt").asString(""))
              && video.path("disposition").path("attached_pic").asInt(0) == 0;
      for (JsonNode sideData : video.path("side_data_list")) {
        // Let FFmpeg apply display rotation before checking the output dimensions.
        if (sideData.path("rotation").asInt(0) != 0) {
          copyable = false;
        }
      }
      double duration = root.path("format").path("duration").asDouble(0.0);
      return new VideoProbe(
          width, height, Math.max(0.0, duration), copyable, video.path("bit_rate").asLong(0));
    } catch (IOException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new IOException("Could not parse ffprobe output", ex);
    }
  }

  private String runCommand(List<String> command, Duration timeout) throws IOException {
    ProcessBuilder builder = new ProcessBuilder(command);
    builder.redirectErrorStream(false);
    Process process = builder.start();

    String stdout;
    String stderr;
    try (var outStream = process.getInputStream();
        var errStream = process.getErrorStream()) {
      byte[] outBytes = outStream.readAllBytes();
      byte[] errBytes = errStream.readAllBytes();
      boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
      if (!finished) {
        process.destroyForcibly();
        throw new IOException("Media processing command timed out after " + timeout);
      }
      stdout = new String(outBytes, StandardCharsets.UTF_8);
      stderr = new String(errBytes, StandardCharsets.UTF_8);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      process.destroyForcibly();
      throw new IOException("Media processing interrupted", ex);
    }

    if (process.exitValue() != 0) {
      String summary = stderr.isBlank() ? "exit code " + process.exitValue() : stderr.trim();
      if (summary.length() > 500) {
        summary = summary.substring(0, 500);
      }
      throw new IOException("FFmpeg command failed: " + summary);
    }
    return stdout;
  }

  private record VideoProbe(
      int width, int height, double durationSeconds, boolean copyable, long videoBitrate) {
    boolean canRemux(VideoTranscodeOptions options) {
      return copyable
          && width % 2 == 0
          && height % 2 == 0
          && width <= options.maxWidth()
          && height <= options.maxHeight();
    }

    boolean lowBitrate() {
      return videoBitrate > 0 && videoBitrate <= COPY_MAX_VIDEO_BITS_PER_SECOND;
    }
  }
}
