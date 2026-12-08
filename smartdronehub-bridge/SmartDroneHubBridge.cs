using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Globalization;
using System.IO;
using System.IO.Pipes;
using System.IO.Ports;
using System.Net;
using System.Net.Sockets;
using System.Net.WebSockets;
using System.Reflection;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;
using Microsoft.Win32;

[assembly: AssemblyTitle("SmartDroneHub Bridge")]
[assembly: AssemblyProduct("SmartDroneInspection Companion Telemetry Bridge")]
[assembly: AssemblyVersion("1.0.0.0")]
[assembly: AssemblyFileVersion("1.0.0.0")]

namespace SmartDroneHubBridge
{
    internal static class Program
    {
        private const string MutexName = "Local\\SmartDroneHubBridge_SingleInstance_v1";
        private const string PipeName = "SmartDroneHubBridge_IPC_v1";
        private const string DefaultWsUrl = "wss://smartdroneinspection.duckdns.org/api/v1/ws/telemetry";
        private const string DefaultPortalUrl = "https://smartdroneinspection.duckdns.org";

        [STAThread]
        private static int Main(string[] args)
        {
            ConfigureSecurityProtocol();

            bool noSelfCopy = false;
            bool noRegister = false;
            string initialUri = null;
            for (int i = 0; i < args.Length; i++)
            {
                string arg = args[i] ?? "";
                if (string.Equals(arg, "--self-test", StringComparison.OrdinalIgnoreCase))
                {
                    return SelfTests.Run();
                }
                if (string.Equals(arg, "--no-self-copy", StringComparison.OrdinalIgnoreCase))
                {
                    noSelfCopy = true;
                }
                else if (string.Equals(arg, "--no-register", StringComparison.OrdinalIgnoreCase))
                {
                    noRegister = true;
                }
                else if (arg.StartsWith("smartdronehub://", StringComparison.OrdinalIgnoreCase))
                {
                    initialUri = arg;
                }
            }

            string targetExe = noRegister ? null : InstallHelper.EnsureInstalled(noSelfCopy, initialUri);
            if (!string.IsNullOrEmpty(targetExe))
            {
                try
                {
                    string relaunchArgs = string.IsNullOrEmpty(initialUri) ? "" : "\"" + initialUri + "\"";
                    Process.Start(new ProcessStartInfo(targetExe, relaunchArgs) { UseShellExecute = true });
                    return 0;
                }
                catch
                {
                    // Fall through and run from current location if relaunch fails
                }
            }

            bool createdNew;
            using (Mutex mutex = new Mutex(true, MutexName, out createdNew))
            {
                if (!createdNew)
                {
                    if (!string.IsNullOrEmpty(initialUri))
                    {
                        SendUriToRunningInstance(initialUri);
                    }
                    else
                    {
                        SendUriToRunningInstance("smartdronehub://ping");
                    }
                    return 0;
                }

                Application.EnableVisualStyles();
                Application.SetCompatibleTextRenderingDefault(false);
                Application.Run(new BridgeApplicationContext(initialUri));
                GC.KeepAlive(mutex);
                return 0;
            }
        }

        private static void SendUriToRunningInstance(string uri)
        {
            try
            {
                using (NamedPipeClientStream client = new NamedPipeClientStream(".", PipeName, PipeDirection.Out))
                {
                    client.Connect(2000);
                    byte[] bytes = Encoding.UTF8.GetBytes(uri + "\n");
                    client.Write(bytes, 0, bytes.Length);
                    client.Flush();
                }
            }
            catch
            {
                // Ignore transient IPC error if existing process is shutting down
            }
        }

        internal static string ResolveDefaultWsUrl() { return DefaultWsUrl; }
        internal static string ResolveDefaultPortalUrl() { return DefaultPortalUrl; }
        internal static string ResolvePipeName() { return PipeName; }

        private static void ConfigureSecurityProtocol()
        {
            try
            {
                ServicePointManager.SecurityProtocol =
                    SecurityProtocolType.Tls12 | SecurityProtocolType.Tls11 | SecurityProtocolType.Tls | (SecurityProtocolType)12288;
            }
            catch
            {
                ServicePointManager.SecurityProtocol =
                    SecurityProtocolType.Tls12 | SecurityProtocolType.Tls11 | SecurityProtocolType.Tls;
            }
        }
    }

    internal static class InstallHelper
    {
        private const string ProtocolScheme = "smartdronehub";
        private const string RunKeyPath = "Software\\Microsoft\\Windows\\CurrentVersion\\Run";
        private const string AppValueName = "SmartDroneHubBridge";

        public static string EnsureInstalled(bool noSelfCopy, string initialUri)
        {
            string currentExe = Assembly.GetExecutingAssembly().Location;
            string installDir = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "SmartDroneHubBridge");
            string installedExe = Path.Combine(installDir, "SmartDroneHubBridge.exe");

            string registeredExe = currentExe;
            if (!noSelfCopy && !PathsEqual(currentExe, installedExe))
            {
                try
                {
                    Directory.CreateDirectory(installDir);
                    bool shouldCopy = !File.Exists(installedExe);
                    if (!shouldCopy)
                    {
                        DateTime srcTime = File.GetLastWriteTimeUtc(currentExe);
                        DateTime dstTime = File.GetLastWriteTimeUtc(installedExe);
                        long srcLen = new FileInfo(currentExe).Length;
                        long dstLen = new FileInfo(installedExe).Length;
                        shouldCopy = srcTime > dstTime || srcLen != dstLen;
                    }
                    if (shouldCopy)
                    {
                        CopyWithUpgradeRetry(currentExe, installedExe);
                    }
                    registeredExe = installedExe;
                    RegisterProtocolAndStartup(registeredExe);
                    return installedExe;
                }
                catch
                {
                    registeredExe = File.Exists(installedExe) ? installedExe : currentExe;
                }
            }

            RegisterProtocolAndStartup(registeredExe);
            return null;
        }

        private static void CopyWithUpgradeRetry(string sourceExe, string targetExe)
        {
            try
            {
                File.Copy(sourceExe, targetExe, true);
                return;
            }
            catch (IOException)
            {
            }
            catch (UnauthorizedAccessException)
            {
            }

            // Ask any older running tray instance to exit so it releases its file lock, then retry.
            try
            {
                using (NamedPipeClientStream client = new NamedPipeClientStream(".", Program.ResolvePipeName(), PipeDirection.Out))
                {
                    client.Connect(1200);
                    byte[] quitCmd = Encoding.UTF8.GetBytes("smartdronehub://quit\n");
                    client.Write(quitCmd, 0, quitCmd.Length);
                    client.Flush();
                }
            }
            catch
            {
            }

            Exception lastError = null;
            for (int attempt = 0; attempt < 16; attempt++)
            {
                Thread.Sleep(150);
                try
                {
                    File.Copy(sourceExe, targetExe, true);
                    return;
                }
                catch (IOException ex)
                {
                    lastError = ex;
                }
                catch (UnauthorizedAccessException ex)
                {
                    lastError = ex;
                }
            }

            if (lastError != null)
            {
                throw lastError;
            }
        }

        public static void RegisterProtocolAndStartup(string exePath)
        {
            try
            {
                using (RegistryKey schemeKey = Registry.CurrentUser.CreateSubKey("Software\\Classes\\" + ProtocolScheme))
                {
                    if (schemeKey != null)
                    {
                        schemeKey.SetValue("", "URL:SmartDroneHub Protocol");
                        schemeKey.SetValue("URL Protocol", "");
                        using (RegistryKey cmdKey = schemeKey.CreateSubKey("shell\\open\\command"))
                        {
                            if (cmdKey != null)
                            {
                                cmdKey.SetValue("", "\"" + exePath + "\" \"%1\"");
                            }
                        }
                    }
                }
            }
            catch
            {
                // Registry write failures should not crash telemetry bridge
            }

            try
            {
                if (!HasStartupDisabledFlag())
                {
                    SetAutoStartEnabled(true, exePath);
                }
            }
            catch
            {
                // Non-fatal
            }
        }

        public static bool IsAutoStartEnabled()
        {
            try
            {
                using (RegistryKey runKey = Registry.CurrentUser.OpenSubKey(RunKeyPath, false))
                {
                    return runKey != null && runKey.GetValue(AppValueName) != null;
                }
            }
            catch
            {
                return false;
            }
        }

        public static void SetAutoStartEnabled(bool enabled, string exePath)
        {
            string target = string.IsNullOrEmpty(exePath) ? Assembly.GetExecutingAssembly().Location : exePath;
            using (RegistryKey runKey = Registry.CurrentUser.CreateSubKey(RunKeyPath))
            {
                if (runKey != null)
                {
                    if (enabled)
                    {
                        runKey.SetValue(AppValueName, "\"" + target + "\"");
                        ClearStartupDisabledFlag();
                    }
                    else
                    {
                        runKey.DeleteValue(AppValueName, false);
                        SetStartupDisabledFlag();
                    }
                }
            }
        }

        private static string PrefFilePath()
        {
            return Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "SmartDroneHubBridge",
                "autostart.disabled");
        }

        private static bool HasStartupDisabledFlag()
        {
            return File.Exists(PrefFilePath());
        }

        private static void SetStartupDisabledFlag()
        {
            string path = PrefFilePath();
            Directory.CreateDirectory(Path.GetDirectoryName(path));
            File.WriteAllText(path, "1");
        }

        private static void ClearStartupDisabledFlag()
        {
            string path = PrefFilePath();
            if (File.Exists(path))
            {
                File.Delete(path);
            }
        }

        private static bool PathsEqual(string a, string b)
        {
            return string.Equals(Path.GetFullPath(a), Path.GetFullPath(b), StringComparison.OrdinalIgnoreCase);
        }
    }

    internal static class SecurityPolicy
    {
        private static readonly HashSet<string> AllowedWsHosts = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
        {
            "smartdroneinspection.duckdns.org",
            "localhost",
            "127.0.0.1"
        };

        public static bool IsAllowedOrigin(string origin)
        {
            if (string.IsNullOrEmpty(origin))
            {
                return false;
            }
            Uri parsed;
            if (!Uri.TryCreate(origin.Trim(), UriKind.Absolute, out parsed))
            {
                return false;
            }
            bool isHttp = string.Equals(parsed.Scheme, "http", StringComparison.OrdinalIgnoreCase);
            bool isHttps = string.Equals(parsed.Scheme, "https", StringComparison.OrdinalIgnoreCase);
            if (!isHttp && !isHttps)
            {
                return false;
            }
            if (string.Equals(parsed.Host, "smartdroneinspection.duckdns.org", StringComparison.OrdinalIgnoreCase))
            {
                return isHttps || isHttp;
            }
            return string.Equals(parsed.Host, "localhost", StringComparison.OrdinalIgnoreCase)
                || string.Equals(parsed.Host, "127.0.0.1", StringComparison.Ordinal);
        }

        public static string ValidateAndBuildWsUri(string rawWsUrl, string ticket, string resumeToken)
        {
            string baseUrl = string.IsNullOrEmpty(rawWsUrl) ? Program.ResolveDefaultWsUrl() : rawWsUrl.Trim();
            Uri parsed;
            if (!Uri.TryCreate(baseUrl, UriKind.Absolute, out parsed))
            {
                return null;
            }
            if (!AllowedWsHosts.Contains(parsed.Host))
            {
                return null;
            }
            bool isLocal = string.Equals(parsed.Host, "localhost", StringComparison.OrdinalIgnoreCase)
                || string.Equals(parsed.Host, "127.0.0.1", StringComparison.Ordinal);
            if (!isLocal && !string.Equals(parsed.Scheme, "wss", StringComparison.OrdinalIgnoreCase))
            {
                return null;
            }
            if (isLocal && !string.Equals(parsed.Scheme, "ws", StringComparison.OrdinalIgnoreCase)
                && !string.Equals(parsed.Scheme, "wss", StringComparison.OrdinalIgnoreCase))
            {
                return null;
            }
            if (!parsed.AbsolutePath.StartsWith("/api/v1/ws/", StringComparison.OrdinalIgnoreCase))
            {
                return null;
            }

            string cleanBase = parsed.GetLeftPart(UriPartial.Path);
            if (!string.IsNullOrEmpty(resumeToken))
            {
                return cleanBase + "?resumeToken=" + Uri.EscapeDataString(resumeToken);
            }
            if (string.IsNullOrEmpty(ticket))
            {
                return null;
            }
            return cleanBase + "?ticket=" + Uri.EscapeDataString(ticket);
        }
    }

    internal static class SerialHelper
    {
        private static readonly int[] DefaultBaudRates = new int[] { 57600, 115200, 9600 };

        public static int[] BuildBaudProbeOrder(int preferredBaud)
        {
            List<int> ordered = new List<int>(DefaultBaudRates.Length + 1);
            if (preferredBaud > 0)
            {
                ordered.Add(preferredBaud);
            }
            for (int i = 0; i < DefaultBaudRates.Length; i++)
            {
                if (!ordered.Contains(DefaultBaudRates[i]))
                {
                    ordered.Add(DefaultBaudRates[i]);
                }
            }
            return ordered.ToArray();
        }

        public static string[] ListSortedPortNames()
        {
            string[] raw = new string[0];
            try { raw = SerialPort.GetPortNames(); } catch { }
            return SortPortNames(raw);
        }

        public static string[] SortPortNames(string[] rawPorts)
        {
            if (rawPorts == null || rawPorts.Length == 0)
            {
                return new string[0];
            }
            HashSet<string> seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            List<string> ports = new List<string>(rawPorts.Length);
            for (int i = 0; i < rawPorts.Length; i++)
            {
                string trimmed = (rawPorts[i] ?? "").Trim().ToUpperInvariant();
                if (trimmed.Length == 0 || !seen.Add(trimmed))
                {
                    continue;
                }
                ports.Add(trimmed);
            }
            ports.Sort(delegate(string a, string b)
            {
                int na, nb;
                bool hasA = TryExtractComNumber(a, out na);
                bool hasB = TryExtractComNumber(b, out nb);
                if (hasA && hasB && na != nb) return na.CompareTo(nb);
                return string.Compare(a, b, StringComparison.OrdinalIgnoreCase);
            });
            return ports.ToArray();
        }

        public static bool TryParsePortName(string rawPort, out string normalizedPort)
        {
            normalizedPort = null;
            if (string.IsNullOrEmpty(rawPort))
            {
                return true;
            }
            string trimmed = rawPort.Trim().ToUpperInvariant();
            if (trimmed.Length == 0
                || string.Equals(trimmed, "NONE", StringComparison.Ordinal)
                || string.Equals(trimmed, "DISABLED", StringComparison.Ordinal))
            {
                return true;
            }
            if (!Regex.IsMatch(trimmed, "^COM\\d{1,3}$", RegexOptions.CultureInvariant))
            {
                return false;
            }
            normalizedPort = trimmed;
            return true;
        }

        public static string FormatSerialError(string portName, Exception ex)
        {
            string port = string.IsNullOrEmpty(portName) ? "Serial port" : portName;
            if (ex is UnauthorizedAccessException)
            {
                return port + " is busy (close or DISCONNECT Mission Planner / other app)";
            }
            if (ex is IOException || ex is FileNotFoundException)
            {
                return port + " unavailable: " + ex.Message;
            }
            return port + " error: " + (ex != null ? ex.Message : "unknown");
        }

        private static bool TryExtractComNumber(string port, out int number)
        {
            number = 0;
            if (port == null || !port.StartsWith("COM", StringComparison.OrdinalIgnoreCase))
            {
                return false;
            }
            return int.TryParse(port.Substring(3), NumberStyles.Integer, CultureInfo.InvariantCulture, out number);
        }
    }

    internal sealed class TelemetrySnapshot
    {
        public bool Connected;
        public string SignalState;
        public string SourceLabel;
        public double? Latitude;
        public double? Longitude;
        public double? AltitudeMeters;
        public double? GroundSpeedMps;
        public double? HeadingDeg;
        public int? BatteryPercent;
        public int? GpsFixType;
        public int? SatellitesVisible;
        public string FlightMode;
        public bool? Armed;
        public int? CurrentWaypoint;
        public DateTime LastHeartbeatUtc;
    }

    internal sealed class MavlinkParser
    {
        private readonly List<byte> _buffer = new List<byte>(4096);

        public void Feed(byte[] data, int count, Action<MavlinkMessage> onMessage)
        {
            for (int i = 0; i < count; i++)
            {
                _buffer.Add(data[i]);
            }

            while (_buffer.Count > 0)
            {
                byte stx = _buffer[0];
                if (stx == 0xFE)
                {
                    if (_buffer.Count < 8)
                    {
                        break;
                    }
                    int payloadLen = _buffer[1];
                    int frameLen = 8 + payloadLen;
                    if (_buffer.Count < frameLen)
                    {
                        break;
                    }
                    byte sysId = _buffer[3];
                    byte compId = _buffer[4];
                    int msgId = _buffer[5];
                    byte[] payload = new byte[payloadLen];
                    _buffer.CopyTo(6, payload, 0, payloadLen);
                    _buffer.RemoveRange(0, frameLen);
                    onMessage(new MavlinkMessage(sysId, compId, msgId, payload));
                }
                else if (stx == 0xFD)
                {
                    if (_buffer.Count < 12)
                    {
                        break;
                    }
                    int payloadLen = _buffer[1];
                    int incompatFlags = _buffer[2];
                    int sigLen = (incompatFlags & 0x01) != 0 ? 13 : 0;
                    int frameLen = 12 + payloadLen + sigLen;
                    if (_buffer.Count < frameLen)
                    {
                        break;
                    }
                    byte sysId = _buffer[5];
                    byte compId = _buffer[6];
                    int msgId = _buffer[7] | (_buffer[8] << 8) | (_buffer[9] << 16);
                    byte[] payload = new byte[payloadLen];
                    _buffer.CopyTo(10, payload, 0, payloadLen);
                    _buffer.RemoveRange(0, frameLen);
                    onMessage(new MavlinkMessage(sysId, compId, msgId, payload));
                }
                else
                {
                    int next = -1;
                    for (int i = 1; i < _buffer.Count; i++)
                    {
                        if (_buffer[i] == 0xFE || _buffer[i] == 0xFD)
                        {
                            next = i;
                            break;
                        }
                    }
                    if (next < 0)
                    {
                        _buffer.Clear();
                    }
                    else
                    {
                        _buffer.RemoveRange(0, next);
                    }
                }
            }

            if (_buffer.Count > 16384)
            {
                _buffer.Clear();
            }
        }

        public static byte[] BuildRequestDataStreamV1(byte seq, byte targetSys, byte targetComp, ushort rateHz)
        {
            // MAVLink v1 message 66 (REQUEST_DATA_STREAM), payload 6 bytes, CRC_EXTRA = 148
            byte[] packet = new byte[14];
            packet[0] = 0xFE;
            packet[1] = 6;
            packet[2] = seq;
            packet[3] = 255;
            packet[4] = 190;
            packet[5] = 66;
            packet[6] = (byte)(rateHz & 0xFF);
            packet[7] = (byte)((rateHz >> 8) & 0xFF);
            packet[8] = targetSys;
            packet[9] = targetComp;
            packet[10] = 0; // MAV_DATA_STREAM_ALL
            packet[11] = 1; // start

            ushort crc = 0xFFFF;
            for (int i = 1; i <= 11; i++)
            {
                crc = CrcAccumulate(packet[i], crc);
            }
            crc = CrcAccumulate(148, crc);
            packet[12] = (byte)(crc & 0xFF);
            packet[13] = (byte)((crc >> 8) & 0xFF);
            return packet;
        }

        private static ushort CrcAccumulate(byte data, ushort crc)
        {
            byte tmp = (byte)(data ^ (byte)(crc & 0xFF));
            tmp ^= (byte)(tmp << 4);
            return (ushort)((crc >> 8) ^ (tmp << 8) ^ (tmp << 3) ^ (tmp >> 4));
        }
    }

    internal sealed class MavlinkMessage
    {
        public readonly byte SysId;
        public readonly byte CompId;
        public readonly int MsgId;
        public readonly byte[] Payload;

        public MavlinkMessage(byte sysId, byte compId, int msgId, byte[] payload)
        {
            SysId = sysId;
            CompId = compId;
            MsgId = msgId;
            Payload = payload;
        }

        public byte ReadByte(int offset)
        {
            return offset < Payload.Length ? Payload[offset] : (byte)0;
        }

        public sbyte ReadSByte(int offset)
        {
            return unchecked((sbyte)ReadByte(offset));
        }

        public ushort ReadUInt16(int offset)
        {
            return (ushort)(ReadByte(offset) | (ReadByte(offset + 1) << 8));
        }

        public short ReadInt16(int offset)
        {
            return unchecked((short)ReadUInt16(offset));
        }

        public uint ReadUInt32(int offset)
        {
            return (uint)(ReadByte(offset)
                | (ReadByte(offset + 1) << 8)
                | (ReadByte(offset + 2) << 16)
                | (ReadByte(offset + 3) << 24));
        }

        public int ReadInt32(int offset)
        {
            return unchecked((int)ReadUInt32(offset));
        }

        public float ReadSingle(int offset)
        {
            byte[] raw = new byte[4];
            for (int i = 0; i < 4; i++)
            {
                raw[i] = ReadByte(offset + i);
            }
            return BitConverter.ToSingle(raw, 0);
        }
    }

    internal sealed class TelemetryState
    {
        private readonly object _lock = new object();
        private double? _lat;
        private double? _lon;
        private double? _alt;
        private double? _speed;
        private double? _heading;
        private int? _battery;
        private int? _gpsFixType;
        private int? _satellitesVisible;
        private string _flightMode;
        private bool? _armed;
        private int? _waypoint;
        private DateTime _lastHeartbeatUtc = DateTime.MinValue;
        private DateTime _lastSysStatusBatteryUtc = DateTime.MinValue;
        private DateTime _lastBatteryStatusUtc = DateTime.MinValue;
        private string _sourceLabel;
        private bool _hasVehicleHeartbeat;
        private byte _lastTargetSys = 1;
        private byte _lastTargetComp = 1;

        public void Apply(MavlinkMessage msg, string sourceLabel)
        {
            lock (_lock)
            {
                if (msg.SysId == 255)
                {
                    return;
                }

                if (msg.MsgId == 0) // HEARTBEAT
                {
                    uint customMode = msg.ReadUInt32(0);
                    byte mavType = msg.ReadByte(4);
                    byte autopilot = msg.ReadByte(5);
                    byte baseMode = msg.ReadByte(6);

                    // Ignore GCS, invalid autopilots, and peripheral companion/gimbal/camera components
                    if (mavType == 6 || autopilot == 8)
                    {
                        return;
                    }
                    if (msg.CompId != 1 && msg.CompId != 0)
                    {
                        return;
                    }
                    if (_hasVehicleHeartbeat && msg.SysId != _lastTargetSys)
                    {
                        return;
                    }

                    _hasVehicleHeartbeat = true;
                    _lastTargetSys = msg.SysId;
                    _lastTargetComp = msg.CompId;
                    _flightMode = ResolveModeName(mavType, autopilot, customMode);
                    _armed = (baseMode & 128) != 0;
                    _lastHeartbeatUtc = DateTime.UtcNow;
                    _sourceLabel = sourceLabel;
                    return;
                }

                if (_hasVehicleHeartbeat && msg.SysId != _lastTargetSys)
                {
                    return;
                }

                bool fromAutopilotComp = !_hasVehicleHeartbeat || msg.CompId == _lastTargetComp || msg.CompId == 0;

                if (msg.MsgId == 24) // GPS_RAW_INT
                {
                    if (msg.Payload.Length >= 29)
                    {
                        byte fixType = msg.ReadByte(28);
                        _gpsFixType = (int)fixType;
                        if (msg.Payload.Length >= 30)
                        {
                            byte sat = msg.ReadByte(29);
                            _satellitesVisible = sat == 255 ? (int?)null : (int)sat;
                        }
                        if (fixType >= 3 && !_lat.HasValue)
                        {
                            double rawLat = msg.ReadInt32(8) / 1e7;
                            double rawLon = msg.ReadInt32(12) / 1e7;
                            if (IsValidGps(rawLat, rawLon))
                            {
                                _lat = rawLat;
                                _lon = rawLon;
                            }
                        }
                    }
                }
                else if (msg.MsgId == 33 && fromAutopilotComp) // GLOBAL_POSITION_INT
                {
                    double lat = msg.ReadInt32(4) / 1e7;
                    double lon = msg.ReadInt32(8) / 1e7;
                    bool gpsFixOk = !_gpsFixType.HasValue || _gpsFixType.Value >= 3;
                    if (gpsFixOk && IsValidGps(lat, lon))
                    {
                        _lat = lat;
                        _lon = lon;
                    }
                    _alt = Math.Round(msg.ReadInt32(16) / 1000.0, 2);
                    int vx = msg.ReadInt16(20);
                    int vy = msg.ReadInt16(22);
                    _speed = Math.Round(Math.Sqrt((double)vx * vx + (double)vy * vy) / 100.0, 2);
                    ushort hdg = msg.ReadUInt16(26);
                    _heading = hdg == 65535 ? (double?)null : Math.Round(hdg / 100.0, 1);
                }
                else if (msg.MsgId == 74 && fromAutopilotComp) // VFR_HUD
                {
                    float gs = msg.ReadSingle(4);
                    float alt = msg.ReadSingle(8);
                    short hdg = msg.ReadInt16(16);
                    if (!float.IsNaN(gs) && !float.IsInfinity(gs))
                    {
                        _speed = Math.Round(gs, 2);
                    }
                    _heading = Math.Round((double)hdg, 1);
                    if (!_alt.HasValue && !float.IsNaN(alt) && !float.IsInfinity(alt))
                    {
                        _alt = Math.Round(alt, 2);
                    }
                }
                else if (msg.MsgId == 1) // SYS_STATUS
                {
                    int rem = msg.ReadSByte(30);
                    DateTime now = DateTime.UtcNow;
                    if (rem >= 0 && rem <= 100)
                    {
                        _battery = rem;
                        _lastSysStatusBatteryUtc = now;
                    }
                    else if (_lastBatteryStatusUtc == DateTime.MinValue || (now - _lastBatteryStatusUtc).TotalSeconds > 5.0)
                    {
                        _battery = null;
                    }
                }
                else if (msg.MsgId == 147) // BATTERY_STATUS fallback when SYS_STATUS battery is -1/absent
                {
                    if (msg.Payload.Length >= 36 && msg.ReadByte(32) == 0)
                    {
                        int rem = msg.ReadSByte(35);
                        DateTime now = DateTime.UtcNow;
                        if (rem >= 0 && rem <= 100)
                        {
                            _lastBatteryStatusUtc = now;
                            if (!_battery.HasValue || _lastSysStatusBatteryUtc == DateTime.MinValue || (now - _lastSysStatusBatteryUtc).TotalSeconds > 3.0)
                            {
                                _battery = rem;
                            }
                        }
                    }
                }
                else if (msg.MsgId == 42 && fromAutopilotComp) // MISSION_CURRENT
                {
                    _waypoint = msg.ReadUInt16(0);
                }
            }
        }

        public TelemetrySnapshot Snapshot()
        {
            return SnapshotAt(DateTime.UtcNow);
        }

        internal TelemetrySnapshot SnapshotAt(DateTime utcNow)
        {
            lock (_lock)
            {
                bool hasHb = _lastHeartbeatUtc != DateTime.MinValue;
                double ageSec = hasHb ? (utcNow - _lastHeartbeatUtc).TotalSeconds : double.MaxValue;
                string signalState = (hasHb && ageSec <= 5.0)
                    ? "CONNECTED"
                    : ((hasHb && ageSec <= 15.0) ? "DEGRADED" : "DISCONNECTED");
                bool connected = signalState != "DISCONNECTED";
                return new TelemetrySnapshot
                {
                    Connected = connected,
                    SignalState = signalState,
                    SourceLabel = connected ? _sourceLabel : null,
                    Latitude = connected ? _lat : null,
                    Longitude = connected ? _lon : null,
                    AltitudeMeters = connected ? _alt : null,
                    GroundSpeedMps = connected ? _speed : null,
                    HeadingDeg = connected ? _heading : null,
                    BatteryPercent = connected ? _battery : null,
                    GpsFixType = connected ? _gpsFixType : null,
                    SatellitesVisible = connected ? _satellitesVisible : null,
                    FlightMode = connected ? _flightMode : null,
                    Armed = connected ? _armed : null,
                    CurrentWaypoint = connected ? _waypoint : null,
                    LastHeartbeatUtc = _lastHeartbeatUtc
                };
            }
        }

        public void GetTargetIds(out byte sysId, out byte compId)
        {
            lock (_lock)
            {
                sysId = _lastTargetSys;
                compId = _lastTargetComp;
            }
        }

        public static bool IsValidGps(double lat, double lon)
        {
            if (double.IsNaN(lat) || double.IsInfinity(lat) || double.IsNaN(lon) || double.IsInfinity(lon))
            {
                return false;
            }
            if (Math.Abs(lat) > 90.0 || Math.Abs(lon) > 180.0)
            {
                return false;
            }
            return !(Math.Abs(lat) < 1e-6 && Math.Abs(lon) < 1e-6);
        }

        public static string ResolveModeName(byte mavType, byte autopilot, uint customMode)
        {
            if (autopilot == 3) // ArduPilotMega
            {
                if (mavType == 1) // Fixed wing
                {
                    switch (customMode)
                    {
                        case 0: return "MANUAL";
                        case 1: return "CIRCLE";
                        case 2: return "STABILIZE";
                        case 5: return "FBWA";
                        case 6: return "FBWB";
                        case 10: return "AUTO";
                        case 11: return "RTL";
                        case 12: return "LOITER";
                        case 15: return "GUIDED";
                        case 17: return "QSTABILIZE";
                        case 18: return "QHOVER";
                        case 19: return "QLOITER";
                        case 20: return "QLAND";
                        case 21: return "QRTL";
                    }
                }
                else
                {
                    switch (customMode)
                    {
                        case 0: return "STABILIZE";
                        case 1: return "ACRO";
                        case 2: return "ALT_HOLD";
                        case 3: return "AUTO";
                        case 4: return "GUIDED";
                        case 5: return "LOITER";
                        case 6: return "RTL";
                        case 7: return "CIRCLE";
                        case 9: return "LAND";
                        case 11: return "DRIFT";
                        case 13: return "SPORT";
                        case 14: return "FLIP";
                        case 15: return "AUTOTUNE";
                        case 16: return "POSHOLD";
                        case 17: return "BRAKE";
                        case 18: return "THROW";
                        case 20: return "GUIDED_NOGPS";
                        case 21: return "SMART_RTL";
                    }
                }
            }
            else if (autopilot == 12) // PX4
            {
                byte mainMode = (byte)((customMode >> 16) & 0xFF);
                byte subMode = (byte)((customMode >> 24) & 0xFF);
                switch (mainMode)
                {
                    case 1: return "MANUAL";
                    case 2: return "ALTCTL";
                    case 3: return subMode == 2 ? "ORBIT" : "POSCTL";
                    case 4:
                        switch (subMode)
                        {
                            case 1: return "AUTO.READY";
                            case 2: return "AUTO.TAKEOFF";
                            case 3: return "AUTO.LOITER";
                            case 4: return "AUTO.MISSION";
                            case 5: return "AUTO.RTL";
                            case 6: return "AUTO.LAND";
                            case 7: return "AUTO.RTGS";
                            case 8: return "AUTO.FOLLOW_TARGET";
                            case 9: return "AUTO.PRECLAND";
                            default: return "AUTO";
                        }
                    case 5: return "ACRO";
                    case 6: return "OFFBOARD";
                    case 7: return "STABILIZED";
                    case 8: return "RATTITUDE";
                }
            }
            return "MODE_" + customMode.ToString(CultureInfo.InvariantCulture);
        }
    }

    internal static class JsonHelper
    {
        public static string Escape(string s)
        {
            if (s == null) return "null";
            StringBuilder sb = new StringBuilder(s.Length + 4);
            sb.Append('"');
            for (int i = 0; i < s.Length; i++)
            {
                char c = s[i];
                if (c == '\\') sb.Append("\\\\");
                else if (c == '"') sb.Append("\\\"");
                else if (c == '\n') sb.Append("\\n");
                else if (c == '\r') sb.Append("\\r");
                else if (c == '\t') sb.Append("\\t");
                else sb.Append(c);
            }
            sb.Append('"');
            return sb.ToString();
        }

        public static string FormatNullableDouble(double? v, int decimals)
        {
            if (!v.HasValue || double.IsNaN(v.Value) || double.IsInfinity(v.Value)) return "null";
            return Math.Round(v.Value, decimals).ToString(CultureInfo.InvariantCulture);
        }

        public static string FormatNullableInt(int? v)
        {
            return v.HasValue ? v.Value.ToString(CultureInfo.InvariantCulture) : "null";
        }

        public static string FormatNullableBool(bool? v)
        {
            return v.HasValue ? (v.Value ? "true" : "false") : "null";
        }

        public static string BuildStatusJson(TelemetrySnapshot snap, bool streaming, string preferredSerial, string lastError)
        {
            return "{"
                + "\"installed\":true,"
                + "\"version\":\"1.0.2\","
                + "\"mavlinkConnected\":" + (snap.Connected ? "true" : "false") + ","
                + "\"signalState\":" + Escape(snap.SignalState) + ","
                + "\"mavlinkSource\":" + Escape(snap.SourceLabel) + ","
                + "\"streaming\":" + (streaming ? "true" : "false") + ","
                + "\"flightMode\":" + Escape(snap.FlightMode) + ","
                + "\"armed\":" + FormatNullableBool(snap.Armed) + ","
                + "\"batteryPercent\":" + FormatNullableInt(snap.BatteryPercent) + ","
                + "\"gpsFixType\":" + FormatNullableInt(snap.GpsFixType) + ","
                + "\"satellitesVisible\":" + FormatNullableInt(snap.SatellitesVisible) + ","
                + "\"latitude\":" + FormatNullableDouble(snap.Latitude, 6) + ","
                + "\"longitude\":" + FormatNullableDouble(snap.Longitude, 6) + ","
                + "\"altitudeMeters\":" + FormatNullableDouble(snap.AltitudeMeters, 2) + ","
                + "\"serialPort\":" + Escape(preferredSerial) + ","
                + "\"lastError\":" + Escape(lastError)
                + "}";
        }

        public static string BuildTelemetryFrameJson(TelemetrySnapshot snap)
        {
            return "{"
                + "\"type\":\"TELEMETRY\","
                + "\"connected\":" + (snap.Connected ? "true" : "false") + ","
                + "\"signalState\":" + Escape(snap.SignalState) + ","
                + "\"latitude\":" + FormatNullableDouble(snap.Latitude, 6) + ","
                + "\"longitude\":" + FormatNullableDouble(snap.Longitude, 6) + ","
                + "\"altitudeMeters\":" + FormatNullableDouble(snap.AltitudeMeters, 2) + ","
                + "\"groundSpeedMps\":" + FormatNullableDouble(snap.GroundSpeedMps, 2) + ","
                + "\"headingDeg\":" + FormatNullableDouble(snap.HeadingDeg, 1) + ","
                + "\"batteryPercent\":" + FormatNullableInt(snap.BatteryPercent) + ","
                + "\"gpsFixType\":" + FormatNullableInt(snap.GpsFixType) + ","
                + "\"satellitesVisible\":" + FormatNullableInt(snap.SatellitesVisible) + ","
                + "\"flightMode\":" + Escape(snap.FlightMode) + ","
                + "\"armed\":" + FormatNullableBool(snap.Armed) + ","
                + "\"currentWaypoint\":" + FormatNullableInt(snap.CurrentWaypoint)
                + "}";
        }

        public static string ExtractJsonString(string json, string key)
        {
            if (string.IsNullOrEmpty(json)) return null;
            Match m = Regex.Match(json, "\"" + Regex.Escape(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
            if (!m.Success) return null;
            return Regex.Unescape(m.Groups[1].Value);
        }
    }

    internal sealed class BridgeApplicationContext : ApplicationContext
    {
        private readonly NotifyIcon _trayIcon;
        private readonly ToolStripMenuItem _statusItem;
        private readonly ToolStripMenuItem _telemetryItem;
        private readonly ToolStripMenuItem _serialMenuItem;
        private readonly ToolStripMenuItem _autoStartItem;
        private readonly System.Windows.Forms.Timer _uiTimer;
        private readonly TelemetryState _telemetry = new TelemetryState();
        private readonly CancellationTokenSource _shutdownCts = new CancellationTokenSource();
        private readonly object _streamLock = new object();

        private CancellationTokenSource _streamCts;
        private HttpListener _httpListener;
        private volatile bool _isStreaming;
        private volatile bool _shutdownRequested;
        private volatile string _selectedSerialPort;
        private volatile string _lastConnectionError;
        private volatile string _lastSerialError;
        private Icon _iconGray;
        private Icon _iconAmber;
        private Icon _iconGreen;
        private int _lastTrayState = -1;

        public BridgeApplicationContext(string initialUri)
        {
            _iconGray = CreateStatusIcon(Color.FromArgb(140, 146, 154));
            _iconAmber = CreateStatusIcon(Color.FromArgb(245, 158, 11));
            _iconGreen = CreateStatusIcon(Color.FromArgb(22, 163, 74));

            _statusItem = new ToolStripMenuItem("Status: Waiting for Mission Planner / Drone");
            _statusItem.Enabled = false;
            _telemetryItem = new ToolStripMenuItem("Telemetry: —");
            _telemetryItem.Enabled = false;

            _serialMenuItem = new ToolStripMenuItem("USB / Serial Port");
            RefreshSerialMenu();

            _autoStartItem = new ToolStripMenuItem("Start automatically with Windows");
            _autoStartItem.Checked = InstallHelper.IsAutoStartEnabled();
            _autoStartItem.Click += OnToggleAutoStart;

            ToolStripMenuItem disconnectItem = new ToolStripMenuItem("Stop Active Stream");
            disconnectItem.Click += delegate { StopStream(); };

            ToolStripMenuItem openPortalItem = new ToolStripMenuItem("Open SmartDroneInspection Web");
            openPortalItem.Click += delegate
            {
                try { Process.Start(new ProcessStartInfo(Program.ResolveDefaultPortalUrl()) { UseShellExecute = true }); } catch { }
            };

            ToolStripMenuItem exitItem = new ToolStripMenuItem("Exit");
            exitItem.Click += OnExit;

            ContextMenuStrip menu = new ContextMenuStrip();
            menu.Items.Add(_statusItem);
            menu.Items.Add(_telemetryItem);
            menu.Items.Add(new ToolStripSeparator());
            menu.Items.Add(_serialMenuItem);
            menu.Items.Add(_autoStartItem);
            menu.Items.Add(disconnectItem);
            menu.Items.Add(openPortalItem);
            menu.Items.Add(new ToolStripSeparator());
            menu.Items.Add(exitItem);
            menu.Opening += delegate { RefreshSerialMenu(); };

            _trayIcon = new NotifyIcon();
            _trayIcon.Icon = _iconGray;
            _trayIcon.Text = "SmartDroneHub Bridge - Ready";
            _trayIcon.ContextMenuStrip = menu;
            _trayIcon.Visible = true;

            _uiTimer = new System.Windows.Forms.Timer();
            _uiTimer.Interval = 500;
            _uiTimer.Tick += delegate
            {
                if (_shutdownRequested)
                {
                    OnExit(null, EventArgs.Empty);
                    return;
                }
                UpdateTrayStatus();
            };
            _uiTimer.Start();

            StartBackgroundWorkers();

            if (!string.IsNullOrEmpty(initialUri))
            {
                HandleDeepLink(initialUri);
            }
            else
            {
                ShowBalloon("SmartDroneHub Bridge is running", "Listening for Mission Planner (UDP 127.0.0.1:14551) and local SITL (TCP 5762).");
            }
        }

        private void StartBackgroundWorkers()
        {
            Task.Run(delegate { RunUdpListener(_shutdownCts.Token); });
            Task.Run(delegate { RunTcpSitlProbeLoop(_shutdownCts.Token); });
            Task.Run(delegate { RunSerialWorkerLoop(_shutdownCts.Token); });
            Task.Run(delegate { RunLocalHttpServer(_shutdownCts.Token); });
            Task.Run(delegate { RunNamedPipeServer(_shutdownCts.Token); });
        }

        private void RunUdpListener(CancellationToken token)
        {
            while (!token.IsCancellationRequested)
            {
                UdpClient udp = null;
                try
                {
                    udp = new UdpClient(new IPEndPoint(IPAddress.Loopback, 14551));
                    udp.Client.ReceiveTimeout = 1000;
                    MavlinkParser parser = new MavlinkParser();
                    IPEndPoint remote = new IPEndPoint(IPAddress.Any, 0);
                    while (!token.IsCancellationRequested)
                    {
                        try
                        {
                            byte[] data = udp.Receive(ref remote);
                            parser.Feed(data, data.Length, delegate(MavlinkMessage msg)
                            {
                                _telemetry.Apply(msg, "UDP:14551");
                            });
                        }
                        catch (SocketException ex)
                        {
                            if (ex.SocketErrorCode != SocketError.TimedOut)
                            {
                                throw;
                            }
                        }
                    }
                }
                catch
                {
                    Thread.Sleep(2000);
                }
                finally
                {
                    if (udp != null) { try { udp.Close(); } catch { } }
                }
            }
        }

        private void RunTcpSitlProbeLoop(CancellationToken token)
        {
            int[] ports = new int[] { 5762, 5763, 5760 };
            int portIndex = 0;
            byte seq = 0;
            while (!token.IsCancellationRequested)
            {
                // Yield to UDP if live UDP telemetry is already flowing
                TelemetrySnapshot cur = _telemetry.Snapshot();
                if (cur.Connected && cur.SourceLabel != null && !cur.SourceLabel.StartsWith("TCP:", StringComparison.Ordinal))
                {
                    Thread.Sleep(2000);
                    continue;
                }

                int port = ports[portIndex % ports.Length];
                portIndex++;
                TcpClient client = null;
                try
                {
                    client = new TcpClient();
                    IAsyncResult ar = client.BeginConnect(IPAddress.Loopback, port, null, null);
                    if (!ar.AsyncWaitHandle.WaitOne(800))
                    {
                        client.Close();
                        Thread.Sleep(1500);
                        continue;
                    }
                    client.EndConnect(ar);
                    client.ReceiveTimeout = 1500;
                    NetworkStream stream = client.GetStream();
                    MavlinkParser parser = new MavlinkParser();
                    byte[] buf = new byte[2048];
                    DateTime lastReq = DateTime.MinValue;
                    DateTime lastMsg = DateTime.UtcNow;

                    while (!token.IsCancellationRequested)
                    {
                        if ((DateTime.UtcNow - lastReq).TotalSeconds >= 8.0)
                        {
                            byte sysId, compId;
                            _telemetry.GetTargetIds(out sysId, out compId);
                            byte[] req = MavlinkParser.BuildRequestDataStreamV1(seq++, sysId, compId, 4);
                            stream.Write(req, 0, req.Length);
                            lastReq = DateTime.UtcNow;
                        }
                        try
                        {
                            int n = stream.Read(buf, 0, buf.Length);
                            if (n <= 0) break;
                            lastMsg = DateTime.UtcNow;
                            parser.Feed(buf, n, delegate(MavlinkMessage msg)
                            {
                                _telemetry.Apply(msg, "TCP:" + port.ToString(CultureInfo.InvariantCulture));
                            });
                        }
                        catch (IOException)
                        {
                            if ((DateTime.UtcNow - lastMsg).TotalSeconds >= 5.0)
                            {
                                break;
                            }
                        }
                    }
                }
                catch
                {
                    Thread.Sleep(1500);
                }
                finally
                {
                    if (client != null) { try { client.Close(); } catch { } }
                }
            }
        }

        private void RunSerialWorkerLoop(CancellationToken token)
        {
            string lastPort = null;
            int lastWorkingBaud = 0;
            int probeIndex = 0;

            while (!token.IsCancellationRequested)
            {
                string portName = _selectedSerialPort;
                if (string.IsNullOrEmpty(portName))
                {
                    lastPort = null;
                    lastWorkingBaud = 0;
                    probeIndex = 0;
                    _lastSerialError = null;
                    Thread.Sleep(400);
                    continue;
                }

                if (!string.Equals(lastPort, portName, StringComparison.OrdinalIgnoreCase))
                {
                    lastPort = portName;
                    lastWorkingBaud = 0;
                    probeIndex = 0;
                }

                int[] baudOrder = SerialHelper.BuildBaudProbeOrder(lastWorkingBaud);
                int baud = baudOrder[probeIndex % baudOrder.Length];
                SerialPort serial = null;
                bool receivedValidMavlink = false;
                bool switchBaudImmediately = false;
                try
                {
                    serial = new SerialPort(portName, baud, Parity.None, 8, StopBits.One);
                    serial.Handshake = Handshake.None;
                    serial.DtrEnable = true;
                    serial.RtsEnable = true;
                    serial.ReadTimeout = 500;
                    serial.WriteTimeout = 1000;
                    serial.Open();
                    try { serial.DiscardInBuffer(); } catch { }
                    _lastSerialError = null;

                    MavlinkParser parser = new MavlinkParser();
                    byte[] buf = new byte[2048];
                    byte seq = 0;
                    DateTime openedUtc = DateTime.UtcNow;
                    DateTime lastReq = DateTime.MinValue;

                    while (!token.IsCancellationRequested && string.Equals(_selectedSerialPort, portName, StringComparison.OrdinalIgnoreCase))
                    {
                        double requestInterval = receivedValidMavlink ? 8.0 : 1.5;
                        if ((DateTime.UtcNow - lastReq).TotalSeconds >= requestInterval)
                        {
                            byte sysId, compId;
                            _telemetry.GetTargetIds(out sysId, out compId);
                            byte[] req = MavlinkParser.BuildRequestDataStreamV1(seq++, sysId, compId, 4);
                            serial.Write(req, 0, req.Length);
                            lastReq = DateTime.UtcNow;
                        }
                        try
                        {
                            int n = serial.Read(buf, 0, buf.Length);
                            if (n > 0)
                            {
                                parser.Feed(buf, n, delegate(MavlinkMessage msg)
                                {
                                    receivedValidMavlink = true;
                                    lastWorkingBaud = baud;
                                    _lastSerialError = null;
                                    _telemetry.Apply(msg, portName);
                                });
                            }
                        }
                        catch (TimeoutException)
                        {
                        }

                        if (!receivedValidMavlink && (DateTime.UtcNow - openedUtc).TotalSeconds >= 3.0)
                        {
                            probeIndex++;
                            switchBaudImmediately = true;
                            break;
                        }
                    }
                }
                catch (Exception ex)
                {
                    _lastSerialError = SerialHelper.FormatSerialError(portName, ex);
                    if (lastWorkingBaud != 0)
                    {
                        probeIndex++;
                    }
                }
                finally
                {
                    if (serial != null) { try { serial.Close(); serial.Dispose(); } catch { } }
                }

                int delayMs = switchBaudImmediately ? 150 : 1500;
                int waited = 0;
                while (waited < delayMs
                    && !token.IsCancellationRequested
                    && string.Equals(_selectedSerialPort, portName, StringComparison.OrdinalIgnoreCase))
                {
                    int step = Math.Min(200, delayMs - waited);
                    Thread.Sleep(step);
                    waited += step;
                }
            }
        }

        private void RunLocalHttpServer(CancellationToken token)
        {
            HttpListener listener = new HttpListener();
            listener.Prefixes.Add("http://127.0.0.1:18551/");
            _httpListener = listener;
            try
            {
                listener.Start();
            }
            catch
            {
                return;
            }

            while (!token.IsCancellationRequested)
            {
                try
                {
                    HttpListenerContext ctx = listener.GetContext();
                    Task.Run(delegate { HandleHttpRequest(ctx); });
                }
                catch
                {
                    if (token.IsCancellationRequested) break;
                    Thread.Sleep(500);
                }
            }
            try { listener.Stop(); } catch { }
        }

        private void HandleHttpRequest(HttpListenerContext ctx)
        {
            HttpListenerRequest req = ctx.Request;
            HttpListenerResponse resp = ctx.Response;
            try
            {
                string origin = req.Headers["Origin"];
                if (SecurityPolicy.IsAllowedOrigin(origin))
                {
                    resp.Headers["Access-Control-Allow-Origin"] = origin;
                    resp.Headers["Vary"] = "Origin";
                }
                resp.Headers["Access-Control-Allow-Methods"] = "GET, POST, OPTIONS";
                resp.Headers["Access-Control-Allow-Headers"] = "Content-Type";
                resp.Headers["Access-Control-Allow-Private-Network"] = "true";

                if (string.Equals(req.HttpMethod, "OPTIONS", StringComparison.OrdinalIgnoreCase))
                {
                    resp.StatusCode = 204;
                    resp.Close();
                    return;
                }

                string path = req.Url != null ? req.Url.AbsolutePath : "/";
                if (string.Equals(req.HttpMethod, "GET", StringComparison.OrdinalIgnoreCase)
                    && string.Equals(path, "/status", StringComparison.OrdinalIgnoreCase))
                {
                    string body = JsonHelper.BuildStatusJson(_telemetry.Snapshot(), _isStreaming, _selectedSerialPort, ResolveStatusError());
                    WriteJson(resp, 200, body);
                    return;
                }

                if (string.Equals(req.HttpMethod, "POST", StringComparison.OrdinalIgnoreCase)
                    && string.Equals(path, "/serial", StringComparison.OrdinalIgnoreCase))
                {
                    if (!string.IsNullOrEmpty(origin) && !SecurityPolicy.IsAllowedOrigin(origin))
                    {
                        WriteJson(resp, 403, "{\"error\":\"ORIGIN_FORBIDDEN\"}");
                        return;
                    }
                    string reqBody;
                    using (StreamReader reader = new StreamReader(req.InputStream, Encoding.UTF8))
                    {
                        reqBody = reader.ReadToEnd();
                    }
                    string requestedPort = JsonHelper.ExtractJsonString(reqBody, "port");
                    string normalizedPort;
                    if (!SerialHelper.TryParsePortName(requestedPort, out normalizedPort))
                    {
                        WriteJson(resp, 400, "{\"error\":\"INVALID_SERIAL_PORT\"}");
                        return;
                    }
                    SelectSerialPort(normalizedPort);
                    string statusBody = JsonHelper.BuildStatusJson(_telemetry.Snapshot(), _isStreaming, _selectedSerialPort, ResolveStatusError());
                    WriteJson(resp, 200, statusBody);
                    return;
                }

                if (string.Equals(req.HttpMethod, "POST", StringComparison.OrdinalIgnoreCase)
                    && string.Equals(path, "/connect", StringComparison.OrdinalIgnoreCase))
                {
                    if (!string.IsNullOrEmpty(origin) && !SecurityPolicy.IsAllowedOrigin(origin))
                    {
                        WriteJson(resp, 403, "{\"error\":\"ORIGIN_FORBIDDEN\"}");
                        return;
                    }
                    string body;
                    using (StreamReader reader = new StreamReader(req.InputStream, Encoding.UTF8))
                    {
                        body = reader.ReadToEnd();
                    }
                    string ticket = JsonHelper.ExtractJsonString(body, "ticket");
                    string wsUrl = JsonHelper.ExtractJsonString(body, "wsUrl");
                    string fullWsUri = SecurityPolicy.ValidateAndBuildWsUri(wsUrl, ticket, null);
                    if (string.IsNullOrEmpty(fullWsUri))
                    {
                        WriteJson(resp, 400, "{\"error\":\"INVALID_BRIDGE_REQUEST\"}");
                        return;
                    }
                    StartStream(wsUrl, ticket);
                    WriteJson(resp, 202, "{\"accepted\":true}");
                    return;
                }

                if (string.Equals(req.HttpMethod, "POST", StringComparison.OrdinalIgnoreCase)
                    && string.Equals(path, "/disconnect", StringComparison.OrdinalIgnoreCase))
                {
                    StopStream();
                    WriteJson(resp, 200, "{\"disconnected\":true}");
                    return;
                }

                WriteJson(resp, 404, "{\"error\":\"NOT_FOUND\"}");
            }
            catch
            {
                try { resp.StatusCode = 500; resp.Close(); } catch { }
            }
        }

        private static void WriteJson(HttpListenerResponse resp, int status, string json)
        {
            byte[] bytes = Encoding.UTF8.GetBytes(json);
            resp.StatusCode = status;
            resp.ContentType = "application/json; charset=utf-8";
            resp.ContentLength64 = bytes.Length;
            resp.OutputStream.Write(bytes, 0, bytes.Length);
            resp.Close();
        }

        private void RunNamedPipeServer(CancellationToken token)
        {
            while (!token.IsCancellationRequested)
            {
                try
                {
                    using (NamedPipeServerStream server = new NamedPipeServerStream(Program.ResolvePipeName(), PipeDirection.In))
                    {
                        server.WaitForConnection();
                        using (StreamReader reader = new StreamReader(server, Encoding.UTF8))
                        {
                            string line = reader.ReadLine();
                            if (!string.IsNullOrEmpty(line))
                            {
                                HandleDeepLink(line.Trim());
                            }
                        }
                    }
                }
                catch
                {
                    if (token.IsCancellationRequested) break;
                    Thread.Sleep(500);
                }
            }
        }

        private void HandleDeepLink(string rawUri)
        {
            Uri uri;
            if (!Uri.TryCreate(rawUri, UriKind.Absolute, out uri))
            {
                return;
            }
            if (!string.Equals(uri.Scheme, "smartdronehub", StringComparison.OrdinalIgnoreCase))
            {
                return;
            }
            if (string.Equals(uri.Host, "quit", StringComparison.OrdinalIgnoreCase))
            {
                RequestShutdown();
                return;
            }
            if (string.Equals(uri.Host, "ping", StringComparison.OrdinalIgnoreCase))
            {
                ShowBalloon("SmartDroneHub Bridge is active", "Ready for 1-click connection from the web portal.");
                return;
            }
            if (!string.Equals(uri.Host, "connect", StringComparison.OrdinalIgnoreCase))
            {
                return;
            }
            string ticket = GetQueryParam(uri.Query, "ticket");
            string wsUrl = GetQueryParam(uri.Query, "wsUrl");
            if (!string.IsNullOrEmpty(ticket))
            {
                StartStream(wsUrl, ticket);
            }
        }

        private static string GetQueryParam(string query, string key)
        {
            if (string.IsNullOrEmpty(query)) return null;
            string q = query.StartsWith("?", StringComparison.Ordinal) ? query.Substring(1) : query;
            string[] pairs = q.Split('&');
            for (int i = 0; i < pairs.Length; i++)
            {
                int eq = pairs[i].IndexOf('=');
                if (eq <= 0) continue;
                string k = Uri.UnescapeDataString(pairs[i].Substring(0, eq));
                if (string.Equals(k, key, StringComparison.Ordinal))
                {
                    return Uri.UnescapeDataString(pairs[i].Substring(eq + 1).Replace('+', ' '));
                }
            }
            return null;
        }

        private void StartStream(string baseWsUrl, string ticket)
        {
            string validated = SecurityPolicy.ValidateAndBuildWsUri(baseWsUrl, ticket, null);
            if (string.IsNullOrEmpty(validated))
            {
                _lastConnectionError = "Rejected invalid server URL or ticket";
                return;
            }

            CancellationTokenSource streamCts;
            lock (_streamLock)
            {
                if (_streamCts != null)
                {
                    try { _streamCts.Cancel(); } catch { }
                    _streamCts.Dispose();
                }
                _streamCts = CancellationTokenSource.CreateLinkedTokenSource(_shutdownCts.Token);
                streamCts = _streamCts;
                _isStreaming = true;
                _lastConnectionError = null;
            }

            Task.Run(delegate { StreamWebSocketLoop(baseWsUrl, ticket, streamCts.Token); });
        }

        private void StopStream()
        {
            lock (_streamLock)
            {
                if (_streamCts != null)
                {
                    try { _streamCts.Cancel(); } catch { }
                    _streamCts.Dispose();
                    _streamCts = null;
                }
                _isStreaming = false;
            }
        }

        private void StreamWebSocketLoop(string baseWsUrl, string initialTicket, CancellationToken token)
        {
            string resumeToken = null;
            bool usedInitialTicket = false;
            bool sessionEnded = false;

            while (!token.IsCancellationRequested && !sessionEnded)
            {
                string connectUri = !usedInitialTicket
                    ? SecurityPolicy.ValidateAndBuildWsUri(baseWsUrl, initialTicket, null)
                    : SecurityPolicy.ValidateAndBuildWsUri(baseWsUrl, null, resumeToken);

                if (string.IsNullOrEmpty(connectUri))
                {
                    break;
                }
                usedInitialTicket = true;

                ClientWebSocket ws = new ClientWebSocket();
                try
                {
                    ws.Options.KeepAliveInterval = TimeSpan.FromSeconds(20);
                    ws.ConnectAsync(new Uri(connectUri), token).GetAwaiter().GetResult();
                    _lastConnectionError = null;
                    ShowBalloon("Connected to SmartDroneInspection", "Streaming live MAVLink telemetry securely over HTTPS/WSS.");

                    Task receiveTask = Task.Run(delegate
                    {
                        byte[] recvBuf = new byte[4096];
                        while (ws.State == WebSocketState.Open && !token.IsCancellationRequested)
                        {
                            ArraySegment<byte> seg = new ArraySegment<byte>(recvBuf);
                            WebSocketReceiveResult res = ws.ReceiveAsync(seg, token).GetAwaiter().GetResult();
                            if (res.MessageType == WebSocketMessageType.Close)
                            {
                                break;
                            }
                            string text = Encoding.UTF8.GetString(recvBuf, 0, res.Count);
                            string msgType = JsonHelper.ExtractJsonString(text, "type");
                            if (string.Equals(msgType, "CONNECTED", StringComparison.OrdinalIgnoreCase))
                            {
                                string rt = JsonHelper.ExtractJsonString(text, "resumeToken");
                                if (!string.IsNullOrEmpty(rt))
                                {
                                    resumeToken = rt;
                                }
                            }
                            else if (string.Equals(msgType, "SESSION_COMPLETED", StringComparison.OrdinalIgnoreCase)
                                || string.Equals(msgType, "SESSION_REPLACED", StringComparison.OrdinalIgnoreCase)
                                || string.Equals(msgType, "SESSION_CLEARED", StringComparison.OrdinalIgnoreCase))
                            {
                                sessionEnded = true;
                                break;
                            }
                        }
                    });

                    DateTime lastPing = DateTime.UtcNow;
                    while (ws.State == WebSocketState.Open && !token.IsCancellationRequested && !sessionEnded && !receiveTask.IsCompleted)
                    {
                        TelemetrySnapshot snap = _telemetry.Snapshot();
                        string frameJson = JsonHelper.BuildTelemetryFrameJson(snap);
                        byte[] payload = Encoding.UTF8.GetBytes(frameJson);
                        ws.SendAsync(new ArraySegment<byte>(payload), WebSocketMessageType.Text, true, token).GetAwaiter().GetResult();

                        if ((DateTime.UtcNow - lastPing).TotalSeconds >= 20.0)
                        {
                            byte[] ping = Encoding.UTF8.GetBytes("{\"type\":\"PING\"}");
                            ws.SendAsync(new ArraySegment<byte>(ping), WebSocketMessageType.Text, true, token).GetAwaiter().GetResult();
                            lastPing = DateTime.UtcNow;
                        }
                        Thread.Sleep(500);
                    }

                    if (ws.State == WebSocketState.Open)
                    {
                        try { ws.CloseAsync(WebSocketCloseStatus.NormalClosure, "Done", CancellationToken.None).GetAwaiter().GetResult(); } catch { }
                    }
                }
                catch (Exception ex)
                {
                    if (!token.IsCancellationRequested && !sessionEnded)
                    {
                        _lastConnectionError = ex.Message;
                        Thread.Sleep(2000);
                    }
                }
                finally
                {
                    try { ws.Dispose(); } catch { }
                }

                if (string.IsNullOrEmpty(resumeToken))
                {
                    break;
                }
            }

            lock (_streamLock)
            {
                if (_streamCts != null && _streamCts.Token == token)
                {
                    _isStreaming = false;
                }
            }
        }

        private void SelectSerialPort(string portName)
        {
            string normalized = string.IsNullOrEmpty(portName) ? null : portName.Trim().ToUpperInvariant();
            _selectedSerialPort = normalized;
            _lastSerialError = null;
        }

        private string ResolveStatusError()
        {
            if (!string.IsNullOrEmpty(_lastConnectionError)) return _lastConnectionError;
            return _lastSerialError;
        }

        private void RefreshSerialMenu()
        {
            _serialMenuItem.DropDownItems.Clear();
            ToolStripMenuItem noneItem = new ToolStripMenuItem("Disabled (use UDP 14551 / SITL TCP)");
            noneItem.Checked = string.IsNullOrEmpty(_selectedSerialPort);
            noneItem.Click += delegate { SelectSerialPort(null); };
            _serialMenuItem.DropDownItems.Add(noneItem);

            string[] ports = SerialHelper.ListSortedPortNames();
            for (int i = 0; i < ports.Length; i++)
            {
                string p = ports[i];
                ToolStripMenuItem item = new ToolStripMenuItem(p + " (Auto baud)");
                item.Checked = string.Equals(_selectedSerialPort, p, StringComparison.OrdinalIgnoreCase);
                item.Click += delegate { SelectSerialPort(p); };
                _serialMenuItem.DropDownItems.Add(item);
            }
        }

        private void UpdateTrayStatus()
        {
            TelemetrySnapshot snap = _telemetry.Snapshot();
            bool degraded = string.Equals(snap.SignalState, "DEGRADED", StringComparison.OrdinalIgnoreCase);
            int nextState = (_isStreaming && snap.Connected && !degraded) ? 2 : (snap.Connected ? 1 : 0);
            if (nextState != _lastTrayState)
            {
                _lastTrayState = nextState;
                _trayIcon.Icon = nextState == 2 ? _iconGreen : (nextState == 1 ? _iconAmber : _iconGray);
            }

            string statusErr = ResolveStatusError();
            if (_isStreaming)
            {
                _statusItem.Text = snap.Connected
                    ? (degraded
                        ? "Status: Weak signal, holding last telemetry (" + (snap.SourceLabel ?? "MAVLink") + ")"
                        : "Status: Streaming live (" + (snap.SourceLabel ?? "MAVLink") + ")")
                    : "Status: Connected to Web, waiting for Drone heartbeat";
            }
            else if (snap.Connected)
            {
                _statusItem.Text = degraded
                    ? "Status: Weak drone signal (" + (snap.SourceLabel ?? "MAVLink") + ")"
                    : "Status: Drone ready (" + (snap.SourceLabel ?? "MAVLink") + ")";
            }
            else if (!string.IsNullOrEmpty(statusErr))
            {
                string compact = statusErr.Length > 72 ? statusErr.Substring(0, 69) + "..." : statusErr;
                _statusItem.Text = "Status: " + compact;
            }
            else
            {
                _statusItem.Text = "Status: Waiting for Mission Planner (UDP 14551) / SITL";
            }

            if (snap.Connected)
            {
                string mode = snap.FlightMode ?? "—";
                string bat = snap.BatteryPercent.HasValue ? snap.BatteryPercent.Value.ToString(CultureInfo.InvariantCulture) + "%" : "—";
                string alt = snap.AltitudeMeters.HasValue ? snap.AltitudeMeters.Value.ToString("0.0", CultureInfo.InvariantCulture) + "m" : "—";
                _telemetryItem.Text = "Telemetry: " + mode + " | Alt " + alt + " | Bat " + bat;
            }
            else
            {
                _telemetryItem.Text = "Telemetry: —";
            }

            string tip = _isStreaming
                ? (degraded ? "SmartDroneHub: Weak Signal" : "SmartDroneHub: Streaming")
                : (snap.Connected ? "SmartDroneHub: Drone Ready" : "SmartDroneHub: Waiting");
            _trayIcon.Text = tip.Length > 63 ? tip.Substring(0, 63) : tip;
        }

        private void ShowBalloon(string title, string text)
        {
            try
            {
                _trayIcon.ShowBalloonTip(2500, title, text, ToolTipIcon.Info);
            }
            catch
            {
            }
        }

        private void OnToggleAutoStart(object sender, EventArgs e)
        {
            bool next = !_autoStartItem.Checked;
            InstallHelper.SetAutoStartEnabled(next, null);
            _autoStartItem.Checked = next;
        }

        private void RequestShutdown()
        {
            _shutdownRequested = true;
            _shutdownCts.Cancel();
            StopStream();
            HttpListener listener = _httpListener;
            if (listener != null)
            {
                try { listener.Stop(); } catch { }
            }
        }

        private void OnExit(object sender, EventArgs e)
        {
            _shutdownRequested = true;
            _shutdownCts.Cancel();
            StopStream();
            HttpListener listener = _httpListener;
            if (listener != null)
            {
                try { listener.Stop(); } catch { }
            }
            _uiTimer.Stop();
            _trayIcon.Visible = false;
            _trayIcon.Dispose();
            ExitThread();
        }

        private static Icon CreateStatusIcon(Color dotColor)
        {
            Bitmap bmp = new Bitmap(16, 16);
            using (Graphics g = Graphics.FromImage(bmp))
            {
                g.Clear(Color.Transparent);
                using (SolidBrush bg = new SolidBrush(Color.FromArgb(24, 24, 27)))
                {
                    g.FillEllipse(bg, 1, 1, 14, 14);
                }
                using (SolidBrush fg = new SolidBrush(dotColor))
                {
                    g.FillEllipse(fg, 4, 4, 8, 8);
                }
            }
            return Icon.FromHandle(bmp.GetHicon());
        }
    }

    internal static class SelfTests
    {
        public static int Run()
        {
            // 1. Validate wsUrl & browser origin allowlist
            if (!SecurityPolicy.IsAllowedOrigin("https://smartdroneinspection.duckdns.org")) return 8;
            if (!SecurityPolicy.IsAllowedOrigin("http://localhost")) return 8;
            if (!SecurityPolicy.IsAllowedOrigin("http://localhost:8080")) return 8;
            if (!SecurityPolicy.IsAllowedOrigin("http://127.0.0.1:4173")) return 8;
            if (SecurityPolicy.IsAllowedOrigin("https://evil.example.com")) return 9;
            string okProd = SecurityPolicy.ValidateAndBuildWsUri("wss://smartdroneinspection.duckdns.org/api/v1/ws/telemetry", "tk-1", null);
            if (okProd != "wss://smartdroneinspection.duckdns.org/api/v1/ws/telemetry?ticket=tk-1") return 10;
            string okResume = SecurityPolicy.ValidateAndBuildWsUri(null, null, "rt-2");
            if (okResume != "wss://smartdroneinspection.duckdns.org/api/v1/ws/telemetry?resumeToken=rt-2") return 11;
            if (SecurityPolicy.ValidateAndBuildWsUri("wss://evil.example.com/api/v1/ws/telemetry", "tk-1", null) != null) return 12;
            if (SecurityPolicy.ValidateAndBuildWsUri("ws://smartdroneinspection.duckdns.org/api/v1/ws/telemetry", "tk-1", null) != null) return 13;

            // 2. Validate MAVLink v1 GCS ignore + v2 zero-trimmed HEARTBEAT + GLOBAL_POSITION_INT + SYS_STATUS
            TelemetryState state = new TelemetryState();
            MavlinkParser parser = new MavlinkParser();

            // GCS heartbeat (v1, sysid=255, type=6, autopilot=8) must be ignored
            byte[] gcsHb = new byte[] { 0xFE, 9, 0, 255, 190, 0, 0, 0, 0, 0, 6, 8, 0, 3, 3, 0, 0 };
            parser.Feed(gcsHb, gcsHb.Length, delegate(MavlinkMessage m) { state.Apply(m, "UDP:14551"); });
            if (state.Snapshot().Connected) return 20;

            // Aircraft v2 HEARTBEAT truncated at 8 bytes (custom_mode=4 GUIDED, type=2, autopilot=3, base_mode=128+81=209 armed)
            byte[] acHb = new byte[] { 0xFD, 8, 0, 0, 1, 1, 1, 0, 0, 0, 4, 0, 0, 0, 2, 3, 209, 4, 0, 0 };
            parser.Feed(acHb, acHb.Length, delegate(MavlinkMessage m) { state.Apply(m, "UDP:14551"); });
            TelemetrySnapshot s1 = state.Snapshot();
            if (!s1.Connected || s1.FlightMode != "GUIDED" || s1.Armed != true) return 21;

            // GLOBAL_POSITION_INT (v1 msg 33): lat=107626220 (10.762622), lon=1066601720 (106.660172), rel_alt=25000 (25m), vx=300, vy=400 (5.0 m/s), hdg=9000 (90.0 deg)
            byte[] gpiPayload = new byte[28];
            Array.Copy(BitConverter.GetBytes(107626220), 0, gpiPayload, 4, 4);
            Array.Copy(BitConverter.GetBytes(1066601720), 0, gpiPayload, 8, 4);
            Array.Copy(BitConverter.GetBytes(25000), 0, gpiPayload, 16, 4);
            Array.Copy(BitConverter.GetBytes((short)300), 0, gpiPayload, 20, 2);
            Array.Copy(BitConverter.GetBytes((short)400), 0, gpiPayload, 22, 2);
            Array.Copy(BitConverter.GetBytes((ushort)9000), 0, gpiPayload, 26, 2);
            byte[] gpiFrame = new byte[8 + 28];
            gpiFrame[0] = 0xFE; gpiFrame[1] = 28; gpiFrame[3] = 1; gpiFrame[4] = 1; gpiFrame[5] = 33;
            Array.Copy(gpiPayload, 0, gpiFrame, 6, 28);
            parser.Feed(gpiFrame, gpiFrame.Length, delegate(MavlinkMessage m) { state.Apply(m, "UDP:14551"); });

            // SYS_STATUS (v1 msg 1): battery_remaining=87 at offset 30
            byte[] sysFrame = new byte[8 + 31];
            sysFrame[0] = 0xFE; sysFrame[1] = 31; sysFrame[3] = 1; sysFrame[4] = 1; sysFrame[5] = 1;
            sysFrame[6 + 30] = 87;
            parser.Feed(sysFrame, sysFrame.Length, delegate(MavlinkMessage m) { state.Apply(m, "UDP:14551"); });

            TelemetrySnapshot s2 = state.Snapshot();
            if (Math.Abs(s2.Latitude.Value - 10.762622) > 1e-6) return 22;
            if (Math.Abs(s2.Longitude.Value - 106.660172) > 1e-6) return 23;
            if (Math.Abs(s2.AltitudeMeters.Value - 25.0) > 0.01) return 24;
            if (Math.Abs(s2.GroundSpeedMps.Value - 5.0) > 0.01) return 25;
            if (Math.Abs(s2.HeadingDeg.Value - 90.0) > 0.1) return 26;
            if (s2.BatteryPercent != 87) return 27;

            // Verify REQUEST_DATA_STREAM packet length & header
            byte[] req = MavlinkParser.BuildRequestDataStreamV1(0, 1, 1, 4);
            if (req.Length != 14 || req[0] != 0xFE || req[5] != 66) return 30;

            // 3. Validate PX4 mode decoding + non-autopilot CompId filtering
            TelemetryState px4State = new TelemetryState();
            uint px4AutoMission = (4u << 16) | (4u << 24);
            // Companion computer heartbeat (CompId=191) must be ignored
            px4State.Apply(new MavlinkMessage(1, 191, 0, new byte[] { 0, 0, 0, 0, 2, 12, 129, 0, 0 }), "UDP:14551");
            if (px4State.Snapshot().Connected) return 31;

            byte[] px4HbPayload = new byte[9];
            Array.Copy(BitConverter.GetBytes(px4AutoMission), 0, px4HbPayload, 0, 4);
            px4HbPayload[4] = 2;  // MAV_TYPE_QUADROTOR
            px4HbPayload[5] = 12; // MAV_AUTOPILOT_PX4
            px4HbPayload[6] = 129; // armed
            px4State.Apply(new MavlinkMessage(2, 1, 0, px4HbPayload), "UDP:14551");
            TelemetrySnapshot px4Snap = px4State.Snapshot();
            if (!px4Snap.Connected || px4Snap.FlightMode != "AUTO.MISSION" || px4Snap.SignalState != "CONNECTED") return 32;

            // 4. Validate GPS_RAW_INT fix gating (fix_type < 3 blocks GPS update; fix_type >= 3 unlocks)
            byte[] gpsNo3d = new byte[30];
            gpsNo3d[28] = 2; // 2D fix
            gpsNo3d[29] = 5;
            px4State.Apply(new MavlinkMessage(2, 1, 24, gpsNo3d), "UDP:14551");
            px4State.Apply(new MavlinkMessage(2, 1, 33, gpiPayload), "UDP:14551");
            TelemetrySnapshot gatedSnap = px4State.Snapshot();
            if (gatedSnap.Latitude.HasValue || gatedSnap.GpsFixType != 2 || gatedSnap.SatellitesVisible != 5) return 33;

            byte[] gps3d = new byte[30];
            gps3d[28] = 3; // 3D fix
            gps3d[29] = 12;
            px4State.Apply(new MavlinkMessage(2, 1, 24, gps3d), "UDP:14551");
            px4State.Apply(new MavlinkMessage(2, 1, 33, gpiPayload), "UDP:14551");
            TelemetrySnapshot unlockedSnap = px4State.Snapshot();
            if (!unlockedSnap.Latitude.HasValue || unlockedSnap.GpsFixType != 3 || unlockedSnap.SatellitesVisible != 12) return 34;

            // 5. Validate BATTERY_STATUS (MsgId 147) fallback when SYS_STATUS sends -1
            byte[] sysUnknownBat = new byte[31];
            sysUnknownBat[30] = 0xFF; // -1
            px4State.Apply(new MavlinkMessage(2, 1, 1, sysUnknownBat), "UDP:14551");
            byte[] batStatus = new byte[36];
            batStatus[32] = 0; // primary battery id=0
            batStatus[35] = 64;
            px4State.Apply(new MavlinkMessage(2, 1, 147, batStatus), "UDP:14551");
            px4State.Apply(new MavlinkMessage(2, 1, 1, sysUnknownBat), "UDP:14551");
            if (px4State.Snapshot().BatteryPercent != 64) return 35;

            // 6. Validate RF link degradation windows (<=5s CONNECTED, 5..15s DEGRADED, >15s DISCONNECTED)
            DateTime hbTime = unlockedSnap.LastHeartbeatUtc;
            TelemetrySnapshot degSnap = px4State.SnapshotAt(hbTime.AddSeconds(9));
            TelemetrySnapshot discSnap = px4State.SnapshotAt(hbTime.AddSeconds(16));
            if (degSnap.SignalState != "DEGRADED" || !degSnap.Connected || !degSnap.Latitude.HasValue) return 36;
            if (discSnap.SignalState != "DISCONNECTED" || discSnap.Connected || discSnap.Latitude.HasValue) return 37;

            // 7. Validate serial auto-baud order, natural COM port sorting, port parsing, and busy-port messages
            int[] defaultOrder = SerialHelper.BuildBaudProbeOrder(0);
            if (defaultOrder.Length != 3 || defaultOrder[0] != 57600 || defaultOrder[1] != 115200 || defaultOrder[2] != 9600) return 38;
            int[] preferredOrder = SerialHelper.BuildBaudProbeOrder(115200);
            if (preferredOrder.Length != 3 || preferredOrder[0] != 115200 || preferredOrder[1] != 57600 || preferredOrder[2] != 9600) return 39;
            string[] sortedPorts = SerialHelper.SortPortNames(new string[] { "COM10", "com5", "COM5", " ", "COM3" });
            if (sortedPorts.Length != 3 || sortedPorts[0] != "COM3" || sortedPorts[1] != "COM5" || sortedPorts[2] != "COM10") return 40;
            string parsedCom;
            if (!SerialHelper.TryParsePortName("com5", out parsedCom) || parsedCom != "COM5") return 41;
            string parsedEmpty;
            if (!SerialHelper.TryParsePortName("", out parsedEmpty) || parsedEmpty != null) return 42;
            string parsedBad;
            if (SerialHelper.TryParsePortName("../evil", out parsedBad)) return 43;
            string busyMsg = SerialHelper.FormatSerialError("COM5", new UnauthorizedAccessException("Access denied"));
            if (!busyMsg.Contains("COM5") || !busyMsg.Contains("Mission Planner")) return 44;

            Console.WriteLine("SELF_TEST_OK");
            return 0;
        }
    }
}
