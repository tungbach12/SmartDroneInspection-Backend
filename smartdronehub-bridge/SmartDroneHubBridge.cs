using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Globalization;
using System.IO;
using System.IO.Pipes;
using System.IO.Ports;
using System.Net;
using System.Net.NetworkInformation;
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
        private const string ProductionHost = "smartdroneinspection.duckdns.org";

        public static bool IsTailscaleOrLocalHost(string host)
        {
            if (string.IsNullOrEmpty(host))
            {
                return false;
            }
            string trimmed = host.Trim();
            if (string.Equals(trimmed, "localhost", StringComparison.OrdinalIgnoreCase)
                || string.Equals(trimmed, "127.0.0.1", StringComparison.Ordinal))
            {
                return true;
            }
            if (trimmed.EndsWith(".ts.net", StringComparison.OrdinalIgnoreCase) && trimmed.Length > 7)
            {
                return true;
            }
            IPAddress ip;
            if (IPAddress.TryParse(trimmed, out ip) && ip.AddressFamily == AddressFamily.InterNetwork)
            {
                byte[] bytes = ip.GetAddressBytes();
                // Tailscale CGNAT range: 100.64.0.0/10 (100.64.0.0 - 100.127.255.255)
                if (bytes.Length == 4 && bytes[0] == 100 && bytes[1] >= 64 && bytes[1] <= 127)
                {
                    return true;
                }
            }
            return false;
        }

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
            if (string.Equals(parsed.Host, ProductionHost, StringComparison.OrdinalIgnoreCase))
            {
                return isHttps || isHttp;
            }
            return IsTailscaleOrLocalHost(parsed.Host);
        }

        public static string ValidateAndBuildWsUri(string rawWsUrl, string ticket, string resumeToken)
        {
            string baseUrl = string.IsNullOrEmpty(rawWsUrl) ? Program.ResolveDefaultWsUrl() : rawWsUrl.Trim();
            Uri parsed;
            if (!Uri.TryCreate(baseUrl, UriKind.Absolute, out parsed))
            {
                return null;
            }
            bool isProd = string.Equals(parsed.Host, ProductionHost, StringComparison.OrdinalIgnoreCase);
            bool isTrustedDevOrTailscale = IsTailscaleOrLocalHost(parsed.Host);
            if (!isProd && !isTrustedDevOrTailscale)
            {
                return null;
            }
            if (isProd && !string.Equals(parsed.Scheme, "wss", StringComparison.OrdinalIgnoreCase))
            {
                return null;
            }
            if (isTrustedDevOrTailscale
                && !string.Equals(parsed.Scheme, "ws", StringComparison.OrdinalIgnoreCase)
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

        public static bool IsRejectedWebSocketError(Exception ex)
        {
            Exception cur = ex;
            for (int depth = 0; cur != null && depth < 8; depth++, cur = cur.InnerException)
            {
                WebException webEx = cur as WebException;
                if (webEx != null)
                {
                    HttpWebResponse httpResp = webEx.Response as HttpWebResponse;
                    if (httpResp != null)
                    {
                        int code = (int)httpResp.StatusCode;
                        if (code == 400 || code == 401 || code == 403 || code == 404)
                        {
                            return true;
                        }
                    }
                }

                string msg = cur.Message ?? "";
                if (Regex.IsMatch(msg, @"(?:status(?:\s+code)?\s*[:=]?\s*'?|HTTP/[\d.]+\s+|\()(400|401|403|404)\b", RegexOptions.IgnoreCase)
                    || msg.IndexOf("Unauthorized", StringComparison.OrdinalIgnoreCase) >= 0
                    || msg.IndexOf("Forbidden", StringComparison.OrdinalIgnoreCase) >= 0)
                {
                    return true;
                }
            }
            return false;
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

    internal static class UdpTargetHelper
    {
        public const int DefaultExternalUdpPort = 14550;
        public const int DefaultBackpackListenPort = 14555;

        private static string ConfigPath()
        {
            return Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "SmartDroneHubBridge",
                "udp_target.txt");
        }

        public static string LoadTargetSpec()
        {
            try
            {
                string path = ConfigPath();
                if (File.Exists(path))
                {
                    string raw = File.ReadAllText(path, Encoding.UTF8).Trim();
                    string normalized;
                    if (TryNormalizeTargetSpec(raw, out normalized))
                    {
                        return normalized;
                    }
                }
            }
            catch
            {
            }
            return null;
        }

        public static void SaveTargetSpec(string normalizedSpec)
        {
            try
            {
                string path = ConfigPath();
                string dir = Path.GetDirectoryName(path);
                if (!string.IsNullOrEmpty(dir) && !Directory.Exists(dir))
                {
                    Directory.CreateDirectory(dir);
                }
                if (string.IsNullOrEmpty(normalizedSpec))
                {
                    if (File.Exists(path)) File.Delete(path);
                }
                else
                {
                    File.WriteAllText(path, normalizedSpec, Encoding.UTF8);
                }
            }
            catch
            {
            }
        }

        public static bool TryNormalizeTargetSpec(string raw, out string normalized)
        {
            normalized = null;
            if (string.IsNullOrEmpty(raw))
            {
                return true;
            }
            string trimmed = raw.Trim();
            if (trimmed.Length == 0 || string.Equals(trimmed, "AUTO", StringComparison.OrdinalIgnoreCase))
            {
                return true;
            }
            int port = DefaultExternalUdpPort;
            string host = trimmed;
            int colon = trimmed.LastIndexOf(':');
            if (colon > 0 && trimmed.IndexOf(':') == colon)
            {
                host = trimmed.Substring(0, colon).Trim();
                int parsedPort;
                if (!int.TryParse(trimmed.Substring(colon + 1).Trim(), NumberStyles.Integer, CultureInfo.InvariantCulture, out parsedPort)
                    || parsedPort < 1 || parsedPort > 65535)
                {
                    return false;
                }
                port = parsedPort;
            }
            if (!Regex.IsMatch(host, "^[A-Za-z0-9._-]{1,128}$", RegexOptions.CultureInvariant))
            {
                return false;
            }
            normalized = host + ":" + port.ToString(CultureInfo.InvariantCulture);
            return true;
        }

        public static IPEndPoint ResolveEndpoint(string targetSpec)
        {
            if (string.IsNullOrEmpty(targetSpec))
            {
                return null;
            }
            int port = DefaultExternalUdpPort;
            string host = targetSpec;
            int colon = targetSpec.LastIndexOf(':');
            if (colon > 0)
            {
                host = targetSpec.Substring(0, colon);
                int parsedPort;
                if (int.TryParse(targetSpec.Substring(colon + 1), NumberStyles.Integer, CultureInfo.InvariantCulture, out parsedPort))
                {
                    port = parsedPort;
                }
            }
            IPAddress ip;
            if (IPAddress.TryParse(host, out ip) && ip.AddressFamily == AddressFamily.InterNetwork)
            {
                return new IPEndPoint(ip, port);
            }
            try
            {
                IPAddress[] addrs = Dns.GetHostAddresses(host);
                for (int i = 0; i < addrs.Length; i++)
                {
                    if (addrs[i].AddressFamily == AddressFamily.InterNetwork)
                    {
                        return new IPEndPoint(addrs[i], port);
                    }
                }
            }
            catch
            {
            }
            return null;
        }

        public static bool IsOnElrsApSubnet()
        {
            try
            {
                NetworkInterface[] nics = NetworkInterface.GetAllNetworkInterfaces();
                for (int i = 0; i < nics.Length; i++)
                {
                    if (nics[i].OperationalStatus != OperationalStatus.Up)
                    {
                        continue;
                    }
                    IPInterfaceProperties props = nics[i].GetIPProperties();
                    UnicastIPAddressInformationCollection unicasts = props.UnicastAddresses;
                    for (int j = 0; j < unicasts.Count; j++)
                    {
                        IPAddress addr = unicasts[j].Address;
                        if (addr.AddressFamily == AddressFamily.InterNetwork)
                        {
                            byte[] bytes = addr.GetAddressBytes();
                            if (bytes[0] == 10 && bytes[1] == 0 && bytes[2] == 0 && bytes[3] != 1)
                            {
                                return true;
                            }
                        }
                    }
                }
            }
            catch
            {
            }
            return false;
        }

        /// <summary>
        /// Builds the deduplicated list of UDP probe endpoints for ELRS TX Backpack discovery.
        /// ExpressLRS TX Backpack >= 1.5.0 listens for GCS handshakes on UDP 14555 while sending downlink to UDP 14550.
        /// </summary>
        public static List<IPEndPoint> BuildProbeTargets(IPEndPoint activeRemote, IPEndPoint customTarget, bool onElrsApSubnet)
        {
            List<IPEndPoint> targets = new List<IPEndPoint>();
            if (activeRemote != null)
            {
                AddUniqueEndpoint(targets, activeRemote);
                if (customTarget != null &&
                    (!customTarget.Address.Equals(activeRemote.Address) ||
                     (customTarget.Port != DefaultExternalUdpPort && !customTarget.Equals(activeRemote))))
                {
                    AddTargetWithBackpackSibling(targets, customTarget);
                }
                return targets;
            }

            if (customTarget != null)
            {
                AddTargetWithBackpackSibling(targets, customTarget);
            }
            else if (onElrsApSubnet)
            {
                IPAddress apIp = IPAddress.Parse("10.0.0.1");
                AddUniqueEndpoint(targets, new IPEndPoint(apIp, DefaultBackpackListenPort));
                AddUniqueEndpoint(targets, new IPEndPoint(apIp, DefaultExternalUdpPort));
            }

            return targets;
        }

        private static void AddTargetWithBackpackSibling(List<IPEndPoint> targets, IPEndPoint target)
        {
            if (target == null) return;
            if (target.Port == DefaultExternalUdpPort)
            {
                AddUniqueEndpoint(targets, new IPEndPoint(target.Address, DefaultBackpackListenPort));
            }
            AddUniqueEndpoint(targets, target);
        }

        private static void AddUniqueEndpoint(List<IPEndPoint> targets, IPEndPoint candidate)
        {
            if (candidate == null) return;
            for (int i = 0; i < targets.Count; i++)
            {
                if (targets[i].Equals(candidate)) return;
            }
            targets.Add(candidate);
        }
    }

    internal sealed class DebugStatusEvent
    {
        public DateTime RecordedAtUtc;
        public string Category;
        public string Severity;
        public string Text;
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
        public double? BatteryVoltageV;
        public double? BatteryCurrentA;
        public double? Hdop;
        public double? Vdop;
        public double? RollDeg;
        public double? PitchDeg;
        public double? YawDeg;
        public int[] RcChannels;
        public int? RcRssi;
        public int[] ServoOutputs;
        public double? VibrationX;
        public double? VibrationY;
        public double? VibrationZ;
        public uint? Clipping0;
        public uint? Clipping1;
        public uint? Clipping2;
        public int? EkfFlags;
        public double? EkfCompassVariance;
        public double? EkfPosHorizVariance;
        public double? EkfPosVertVariance;
        public double? EkfVelocityVariance;
        public double? BoardVoltageV;
        public int? RadioRssi;
        public int? RadioRemRssi;
        public int? RadioTxBuf;
        public int? RadioRxErrors;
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

            ushort crc = ComputeCrc(packet, 1, 11, 148);
            packet[12] = (byte)(crc & 0xFF);
            packet[13] = (byte)((crc >> 8) & 0xFF);
            return packet;
        }

        public static byte[] BuildGcsHeartbeatV1(byte seq)
        {
            // MAVLink v1 message 0 (HEARTBEAT), payload 9 bytes, CRC_EXTRA = 50
            byte[] packet = new byte[17];
            packet[0] = 0xFE;
            packet[1] = 9;
            packet[2] = seq;
            packet[3] = 255;
            packet[4] = 190;
            packet[5] = 0;
            packet[6 + 4] = 6; // MAV_TYPE_GCS
            packet[6 + 5] = 8; // MAV_AUTOPILOT_INVALID
            packet[6 + 6] = 0;
            packet[6 + 7] = 3; // MAV_STATE_STANDBY
            packet[6 + 8] = 3; // mavlink_version

            ushort crc = ComputeCrc(packet, 1, 14, 50);
            packet[15] = (byte)(crc & 0xFF);
            packet[16] = (byte)((crc >> 8) & 0xFF);
            return packet;
        }

        private static ushort ComputeCrc(byte[] packet, int start, int endInclusive, byte crcExtra)
        {
            ushort crc = 0xFFFF;
            for (int i = start; i <= endInclusive; i++)
            {
                crc = CrcAccumulate(packet[i], crc);
            }
            return CrcAccumulate(crcExtra, crc);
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
        private double? _batteryVoltageV;
        private double? _batteryCurrentA;
        private double? _hdop;
        private double? _vdop;
        private double? _rollDeg;
        private double? _pitchDeg;
        private double? _yawDeg;
        private int[] _rcChannels;
        private int? _rcRssi;
        private int[] _servoOutputs;
        private double? _vibrationX;
        private double? _vibrationY;
        private double? _vibrationZ;
        private uint? _clipping0;
        private uint? _clipping1;
        private uint? _clipping2;
        private int? _ekfFlags;
        private double? _ekfCompassVariance;
        private double? _ekfPosHorizVariance;
        private double? _ekfPosVertVariance;
        private double? _ekfVelocityVariance;
        private double? _boardVoltageV;
        private int? _radioRssi;
        private int? _radioRemRssi;
        private int? _radioTxBuf;
        private int? _radioRxErrors;
        private readonly List<DebugStatusEvent> _pendingEvents = new List<DebugStatusEvent>();
        private string _lastStatusText;
        private DateTime _lastStatusUtc = DateTime.MinValue;

        public void Apply(MavlinkMessage msg, string sourceLabel)
        {
            lock (_lock)
            {
                if (msg.MsgId == 109) // RADIO_STATUS (may arrive from SysId=255 / telemetry radio CompId=68)
                {
                    if (msg.Payload.Length >= 5)
                    {
                        _radioRxErrors = (int)msg.ReadUInt16(0);
                        byte rssi = msg.ReadByte(4);
                        _radioRssi = rssi == 255 ? (int?)null : (int)rssi;
                        if (msg.Payload.Length >= 6)
                        {
                            byte remRssi = msg.ReadByte(5);
                            _radioRemRssi = remRssi == 255 ? (int?)null : (int)remRssi;
                        }
                        if (msg.Payload.Length >= 7)
                        {
                            _radioTxBuf = (int)msg.ReadByte(6);
                        }
                    }
                    return;
                }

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

                if (msg.MsgId == 253) // STATUSTEXT
                {
                    byte sev = msg.ReadByte(0);
                    string txt = ReadAsciiZ(msg.Payload, 1, 50);
                    if (!string.IsNullOrEmpty(txt))
                    {
                        DateTime nowUtc = DateTime.UtcNow;
                        if (!string.Equals(txt, _lastStatusText, StringComparison.Ordinal)
                            || (nowUtc - _lastStatusUtc).TotalSeconds >= 4.0)
                        {
                            _lastStatusText = txt;
                            _lastStatusUtc = nowUtc;
                            AppendPendingEvent("STATUSTEXT", ResolveSeverityName(sev), txt, nowUtc);
                        }
                    }
                    return;
                }

                bool fromAutopilotComp = !_hasVehicleHeartbeat || msg.CompId == _lastTargetComp || msg.CompId == 0;

                if (msg.MsgId == 24) // GPS_RAW_INT
                {
                    if (msg.Payload.Length >= 22)
                    {
                        ushort eph = msg.ReadUInt16(20);
                        _hdop = (eph != 0xFFFF && eph > 0) ? Math.Round(eph / 100.0, 2) : (double?)null;
                        if (msg.Payload.Length >= 24)
                        {
                            ushort epv = msg.ReadUInt16(22);
                            _vdop = (epv != 0xFFFF && epv > 0) ? Math.Round(epv / 100.0, 2) : (double?)null;
                        }
                    }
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
                else if (msg.MsgId == 30 && fromAutopilotComp) // ATTITUDE
                {
                    float rollRad = msg.ReadSingle(4);
                    float pitchRad = msg.ReadSingle(8);
                    float yawRad = msg.ReadSingle(12);
                    const double radToDeg = 180.0 / Math.PI;
                    if (!float.IsNaN(rollRad) && !float.IsInfinity(rollRad))
                    {
                        _rollDeg = Math.Round(rollRad * radToDeg, 1);
                    }
                    if (!float.IsNaN(pitchRad) && !float.IsInfinity(pitchRad))
                    {
                        _pitchDeg = Math.Round(pitchRad * radToDeg, 1);
                    }
                    if (!float.IsNaN(yawRad) && !float.IsInfinity(yawRad))
                    {
                        _yawDeg = Math.Round(yawRad * radToDeg, 1);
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
                else if (msg.MsgId == 36) // SERVO_OUTPUT_RAW
                {
                    int[] servos = new int[8];
                    bool hasAny = false;
                    for (int i = 0; i < 8; i++)
                    {
                        ushort val = msg.ReadUInt16(4 + i * 2);
                        servos[i] = val == 0xFFFF ? 0 : (int)val;
                        if (servos[i] > 0) hasAny = true;
                    }
                    if (hasAny)
                    {
                        _servoOutputs = servos;
                    }
                }
                else if (msg.MsgId == 65) // RC_CHANNELS
                {
                    int[] chans = new int[8];
                    bool hasAny = false;
                    for (int i = 0; i < 8; i++)
                    {
                        ushort val = msg.ReadUInt16(4 + i * 2);
                        chans[i] = val == 0xFFFF ? 0 : (int)val;
                        if (chans[i] > 0) hasAny = true;
                    }
                    if (hasAny)
                    {
                        _rcChannels = chans;
                    }
                    if (msg.Payload.Length >= 42)
                    {
                        byte rssi = msg.ReadByte(41);
                        _rcRssi = rssi == 255 ? (int?)null : (int)rssi;
                    }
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
                    if (msg.Payload.Length >= 16)
                    {
                        ushort mv = msg.ReadUInt16(14);
                        _batteryVoltageV = (mv != 0xFFFF && mv > 0) ? Math.Round(mv / 1000.0, 2) : (double?)null;
                    }
                    if (msg.Payload.Length >= 18)
                    {
                        short ca = msg.ReadInt16(16);
                        _batteryCurrentA = ca >= 0 ? Math.Round(ca / 100.0, 2) : (double?)null;
                    }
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
                else if (msg.MsgId == 193 && fromAutopilotComp) // EKF_STATUS_REPORT
                {
                    float vv = msg.ReadSingle(0);
                    float phv = msg.ReadSingle(4);
                    float pvv = msg.ReadSingle(8);
                    float cv = msg.ReadSingle(12);
                    ushort flags = msg.ReadUInt16(20);
                    if (!float.IsNaN(vv) && !float.IsInfinity(vv)) _ekfVelocityVariance = Math.Round(vv, 3);
                    if (!float.IsNaN(phv) && !float.IsInfinity(phv)) _ekfPosHorizVariance = Math.Round(phv, 3);
                    if (!float.IsNaN(pvv) && !float.IsInfinity(pvv)) _ekfPosVertVariance = Math.Round(pvv, 3);
                    if (!float.IsNaN(cv) && !float.IsInfinity(cv)) _ekfCompassVariance = Math.Round(cv, 3);
                    _ekfFlags = (int)flags;
                }
                else if (msg.MsgId == 241 && fromAutopilotComp) // VIBRATION
                {
                    float vx = msg.ReadSingle(8);
                    float vy = msg.ReadSingle(12);
                    float vz = msg.ReadSingle(16);
                    if (!float.IsNaN(vx) && !float.IsInfinity(vx)) _vibrationX = Math.Round(vx, 2);
                    if (!float.IsNaN(vy) && !float.IsInfinity(vy)) _vibrationY = Math.Round(vy, 2);
                    if (!float.IsNaN(vz) && !float.IsInfinity(vz)) _vibrationZ = Math.Round(vz, 2);
                    _clipping0 = msg.ReadUInt32(20);
                    _clipping1 = msg.ReadUInt32(24);
                    _clipping2 = msg.ReadUInt32(28);
                }
                else if (msg.MsgId == 125 && fromAutopilotComp) // POWER_STATUS (5V FC BEC rail)
                {
                    if (msg.Payload.Length >= 2)
                    {
                        ushort vccMv = msg.ReadUInt16(0);
                        _boardVoltageV = (vccMv != 0xFFFF && vccMv > 0) ? Math.Round(vccMv / 1000.0, 2) : (double?)null;
                    }
                }
                else if (msg.MsgId == 42 && fromAutopilotComp) // MISSION_CURRENT
                {
                    _waypoint = msg.ReadUInt16(0);
                }
            }
        }

        public List<DebugStatusEvent> PeekPendingEvents(int maxCount)
        {
            lock (_lock)
            {
                int take = Math.Min(maxCount, _pendingEvents.Count);
                List<DebugStatusEvent> copy = new List<DebugStatusEvent>(take);
                for (int i = 0; i < take; i++)
                {
                    copy.Add(_pendingEvents[i]);
                }
                return copy;
            }
        }

        public void AckPendingEvents(int count)
        {
            if (count <= 0) return;
            lock (_lock)
            {
                int removeCount = Math.Min(count, _pendingEvents.Count);
                if (removeCount > 0)
                {
                    _pendingEvents.RemoveRange(0, removeCount);
                }
            }
        }

        private void AppendPendingEvent(string category, string severity, string text, DateTime utcNow)
        {
            if (_pendingEvents.Count >= 120)
            {
                _pendingEvents.RemoveAt(0);
            }
            _pendingEvents.Add(new DebugStatusEvent
            {
                RecordedAtUtc = utcNow,
                Category = category,
                Severity = severity,
                Text = text
            });
        }

        private static string ReadAsciiZ(byte[] payload, int offset, int maxLen)
        {
            if (payload == null || offset >= payload.Length) return "";
            int end = Math.Min(payload.Length, offset + maxLen);
            int len = 0;
            for (int i = offset; i < end; i++)
            {
                if (payload[i] == 0) break;
                len++;
            }
            if (len == 0) return "";
            return Encoding.ASCII.GetString(payload, offset, len).Trim();
        }

        private static string ResolveSeverityName(byte sev)
        {
            switch (sev)
            {
                case 0: return "EMERGENCY";
                case 1: return "ALERT";
                case 2: return "CRITICAL";
                case 3: return "ERROR";
                case 4: return "WARNING";
                case 5: return "NOTICE";
                case 6: return "INFO";
                default: return "DEBUG";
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
                    LastHeartbeatUtc = _lastHeartbeatUtc,
                    BatteryVoltageV = connected ? _batteryVoltageV : null,
                    BatteryCurrentA = connected ? _batteryCurrentA : null,
                    Hdop = connected ? _hdop : null,
                    Vdop = connected ? _vdop : null,
                    RollDeg = connected ? _rollDeg : null,
                    PitchDeg = connected ? _pitchDeg : null,
                    YawDeg = connected ? _yawDeg : null,
                    RcChannels = connected && _rcChannels != null ? (int[])_rcChannels.Clone() : null,
                    RcRssi = connected ? _rcRssi : null,
                    ServoOutputs = connected && _servoOutputs != null ? (int[])_servoOutputs.Clone() : null,
                    VibrationX = connected ? _vibrationX : null,
                    VibrationY = connected ? _vibrationY : null,
                    VibrationZ = connected ? _vibrationZ : null,
                    Clipping0 = connected ? _clipping0 : null,
                    Clipping1 = connected ? _clipping1 : null,
                    Clipping2 = connected ? _clipping2 : null,
                    EkfFlags = connected ? _ekfFlags : null,
                    EkfCompassVariance = connected ? _ekfCompassVariance : null,
                    EkfPosHorizVariance = connected ? _ekfPosHorizVariance : null,
                    EkfPosVertVariance = connected ? _ekfPosVertVariance : null,
                    EkfVelocityVariance = connected ? _ekfVelocityVariance : null,
                    BoardVoltageV = connected ? _boardVoltageV : null,
                    RadioRssi = connected ? _radioRssi : null,
                    RadioRemRssi = connected ? _radioRemRssi : null,
                    RadioTxBuf = connected ? _radioTxBuf : null,
                    RadioRxErrors = connected ? _radioRxErrors : null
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
            return BuildStatusJson(snap, streaming, preferredSerial, null, lastError);
        }

        public static string BuildStatusJson(TelemetrySnapshot snap, bool streaming, string preferredSerial, string udpTarget, string lastError)
        {
            return "{"
                + "\"installed\":true,"
                + "\"version\":\"1.0.6\","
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
                + "\"udpTarget\":" + Escape(udpTarget) + ","
                + "\"lastError\":" + Escape(lastError)
                + "}";
        }

        private static string FormatNullableUInt(uint? v)
        {
            return v.HasValue ? v.Value.ToString(CultureInfo.InvariantCulture) : "null";
        }

        private static string FormatIntArray(int[] arr)
        {
            if (arr == null || arr.Length == 0) return "null";
            StringBuilder sb = new StringBuilder(arr.Length * 6);
            sb.Append('[');
            for (int i = 0; i < arr.Length; i++)
            {
                if (i > 0) sb.Append(',');
                sb.Append(arr[i].ToString(CultureInfo.InvariantCulture));
            }
            sb.Append(']');
            return sb.ToString();
        }

        public static string BuildTelemetryFrameJson(TelemetrySnapshot snap)
        {
            return BuildTelemetryFrameJson(snap, null);
        }

        public static string BuildTelemetryFrameJson(TelemetrySnapshot snap, List<DebugStatusEvent> events)
        {
            StringBuilder sb = new StringBuilder(768);
            sb.Append('{');
            sb.Append("\"type\":\"TELEMETRY\",");
            sb.Append("\"connected\":").Append(snap.Connected ? "true" : "false").Append(',');
            sb.Append("\"signalState\":").Append(Escape(snap.SignalState)).Append(',');
            sb.Append("\"latitude\":").Append(FormatNullableDouble(snap.Latitude, 6)).Append(',');
            sb.Append("\"longitude\":").Append(FormatNullableDouble(snap.Longitude, 6)).Append(',');
            sb.Append("\"altitudeMeters\":").Append(FormatNullableDouble(snap.AltitudeMeters, 2)).Append(',');
            sb.Append("\"groundSpeedMps\":").Append(FormatNullableDouble(snap.GroundSpeedMps, 2)).Append(',');
            sb.Append("\"headingDeg\":").Append(FormatNullableDouble(snap.HeadingDeg, 1)).Append(',');
            sb.Append("\"batteryPercent\":").Append(FormatNullableInt(snap.BatteryPercent)).Append(',');
            sb.Append("\"gpsFixType\":").Append(FormatNullableInt(snap.GpsFixType)).Append(',');
            sb.Append("\"satellitesVisible\":").Append(FormatNullableInt(snap.SatellitesVisible)).Append(',');
            sb.Append("\"flightMode\":").Append(Escape(snap.FlightMode)).Append(',');
            sb.Append("\"armed\":").Append(FormatNullableBool(snap.Armed)).Append(',');
            sb.Append("\"currentWaypoint\":").Append(FormatNullableInt(snap.CurrentWaypoint)).Append(',');
            sb.Append("\"debug\":{");
            sb.Append("\"mavlinkSource\":").Append(Escape(snap.SourceLabel)).Append(',');
            sb.Append("\"batteryVoltageV\":").Append(FormatNullableDouble(snap.BatteryVoltageV, 2)).Append(',');
            sb.Append("\"batteryCurrentA\":").Append(FormatNullableDouble(snap.BatteryCurrentA, 2)).Append(',');
            sb.Append("\"hdop\":").Append(FormatNullableDouble(snap.Hdop, 2)).Append(',');
            sb.Append("\"vdop\":").Append(FormatNullableDouble(snap.Vdop, 2)).Append(',');
            sb.Append("\"rollDeg\":").Append(FormatNullableDouble(snap.RollDeg, 1)).Append(',');
            sb.Append("\"pitchDeg\":").Append(FormatNullableDouble(snap.PitchDeg, 1)).Append(',');
            sb.Append("\"yawDeg\":").Append(FormatNullableDouble(snap.YawDeg, 1)).Append(',');
            sb.Append("\"rcChannels\":").Append(FormatIntArray(snap.RcChannels)).Append(',');
            sb.Append("\"rcRssi\":").Append(FormatNullableInt(snap.RcRssi)).Append(',');
            sb.Append("\"servoOutputs\":").Append(FormatIntArray(snap.ServoOutputs)).Append(',');
            sb.Append("\"vibrationX\":").Append(FormatNullableDouble(snap.VibrationX, 2)).Append(',');
            sb.Append("\"vibrationY\":").Append(FormatNullableDouble(snap.VibrationY, 2)).Append(',');
            sb.Append("\"vibrationZ\":").Append(FormatNullableDouble(snap.VibrationZ, 2)).Append(',');
            sb.Append("\"clipping0\":").Append(FormatNullableUInt(snap.Clipping0)).Append(',');
            sb.Append("\"clipping1\":").Append(FormatNullableUInt(snap.Clipping1)).Append(',');
            sb.Append("\"clipping2\":").Append(FormatNullableUInt(snap.Clipping2)).Append(',');
            sb.Append("\"ekfFlags\":").Append(FormatNullableInt(snap.EkfFlags)).Append(',');
            sb.Append("\"ekfCompassVariance\":").Append(FormatNullableDouble(snap.EkfCompassVariance, 3)).Append(',');
            sb.Append("\"ekfPosHorizVariance\":").Append(FormatNullableDouble(snap.EkfPosHorizVariance, 3)).Append(',');
            sb.Append("\"ekfPosVertVariance\":").Append(FormatNullableDouble(snap.EkfPosVertVariance, 3)).Append(',');
            sb.Append("\"ekfVelocityVariance\":").Append(FormatNullableDouble(snap.EkfVelocityVariance, 3)).Append(',');
            sb.Append("\"boardVoltageV\":").Append(FormatNullableDouble(snap.BoardVoltageV, 2)).Append(',');
            sb.Append("\"radioRssi\":").Append(FormatNullableInt(snap.RadioRssi)).Append(',');
            sb.Append("\"radioRemRssi\":").Append(FormatNullableInt(snap.RadioRemRssi)).Append(',');
            sb.Append("\"radioTxBuf\":").Append(FormatNullableInt(snap.RadioTxBuf)).Append(',');
            sb.Append("\"radioRxErrors\":").Append(FormatNullableInt(snap.RadioRxErrors));
            sb.Append('}');
            if (events != null && events.Count > 0)
            {
                sb.Append(",\"debugEvents\":[");
                for (int i = 0; i < events.Count; i++)
                {
                    if (i > 0) sb.Append(',');
                    DebugStatusEvent ev = events[i];
                    sb.Append('{');
                    sb.Append("\"recordedAt\":").Append(Escape(ev.RecordedAtUtc.ToString("yyyy-MM-ddTHH:mm:ss.fffZ", CultureInfo.InvariantCulture))).Append(',');
                    sb.Append("\"category\":").Append(Escape(ev.Category)).Append(',');
                    sb.Append("\"severity\":").Append(Escape(ev.Severity)).Append(',');
                    sb.Append("\"message\":").Append(Escape(ev.Text));
                    sb.Append('}');
                }
                sb.Append(']');
            }
            sb.Append('}');
            return sb.ToString();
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
        private readonly ToolStripMenuItem _udpTargetMenuItem;
        private readonly ToolStripMenuItem _autoStartItem;
        private readonly ToolStripMenuItem _disconnectItem;
        private readonly System.Windows.Forms.Timer _uiTimer;
        private readonly TelemetryState _telemetry = new TelemetryState();
        private readonly CancellationTokenSource _shutdownCts = new CancellationTokenSource();
        private readonly object _streamLock = new object();

        private CancellationTokenSource _streamCts;
        private HttpListener _httpListener;
        private TcpListener _tcpFallbackListener;
        private volatile bool _isStreaming;
        private volatile bool _wsConnected;
        private volatile bool _shutdownRequested;
        private volatile string _selectedSerialPort;
        private volatile string _configuredUdpTarget;
        private volatile string _lastConnectionError;
        private volatile string _lastSerialError;
        private volatile string _lastUdpError;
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

            _configuredUdpTarget = UdpTargetHelper.LoadTargetSpec();

            _serialMenuItem = new ToolStripMenuItem("USB / Serial Port");
            RefreshSerialMenu();

            _udpTargetMenuItem = new ToolStripMenuItem("ELRS / Wi-Fi Target (UDP 14550)");
            RefreshUdpTargetMenu();

            _autoStartItem = new ToolStripMenuItem("Start automatically with Windows");
            _autoStartItem.Checked = InstallHelper.IsAutoStartEnabled();
            _autoStartItem.Click += OnToggleAutoStart;

            _disconnectItem = new ToolStripMenuItem("Stop Active Stream");
            _disconnectItem.Enabled = false;
            _disconnectItem.Click += delegate { StopStream(); };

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
            menu.Items.Add(_udpTargetMenuItem);
            menu.Items.Add(_autoStartItem);
            menu.Items.Add(_disconnectItem);
            menu.Items.Add(openPortalItem);
            menu.Items.Add(new ToolStripSeparator());
            menu.Items.Add(exitItem);
            menu.Opening += delegate
            {
                RefreshSerialMenu();
                RefreshUdpTargetMenu();
            };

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
                ShowBalloon("SmartDroneHub Bridge is running", "Listening on UDP 0.0.0.0:14550 (ELRS/GX12), UDP 127.0.0.1:14551 (MP), and SITL TCP 5762.");
            }
        }

        private void StartBackgroundWorkers()
        {
            Task.Run(delegate { RunUdpListener(_shutdownCts.Token); });
            Task.Run(delegate { RunUdpExternalListener(_shutdownCts.Token); });
            Task.Run(delegate { RunTcpSitlProbeLoop(_shutdownCts.Token); });
            Task.Run(delegate { RunSerialWorkerLoop(_shutdownCts.Token); });
            Task.Run(delegate { RunLocalHttpServer(_shutdownCts.Token); });
            Task.Run(delegate { RunNamedPipeServer(_shutdownCts.Token); });
        }

        private void RunUdpExternalListener(CancellationToken token)
        {
            byte seq = 0;
            while (!token.IsCancellationRequested)
            {
                UdpClient udp = null;
                try
                {
                    udp = new UdpClient(new IPEndPoint(IPAddress.Any, UdpTargetHelper.DefaultExternalUdpPort));
                    udp.Client.ReceiveTimeout = 500;
                    _lastUdpError = null;
                    MavlinkParser parser = new MavlinkParser();
                    IPEndPoint remote = new IPEndPoint(IPAddress.Any, 0);
                    IPEndPoint lastRemote = null;
                    DateTime lastRemoteUtc = DateTime.MinValue;
                    DateTime lastHandshakeUtc = DateTime.MinValue;
                    string lastTargetResolvedFor = null;
                    IPEndPoint cachedCustomTarget = null;

                    while (!token.IsCancellationRequested)
                    {
                        bool gotNewRemote = false;
                        try
                        {
                            byte[] data = udp.Receive(ref remote);
                            if (remote != null && remote.Address != null && !IPAddress.IsLoopback(remote.Address))
                            {
                                bool changed = lastRemote == null || !lastRemote.Equals(remote);
                                lastRemote = new IPEndPoint(remote.Address, remote.Port);
                                lastRemoteUtc = DateTime.UtcNow;
                                if (changed) gotNewRemote = true;
                            }
                            string label = (remote != null && remote.Address != null)
                                ? ("UDP:14550 (" + remote.Address.ToString() + ")")
                                : "UDP:14550";
                            parser.Feed(data, data.Length, delegate(MavlinkMessage msg)
                            {
                                _telemetry.Apply(msg, label);
                            });
                        }
                        catch (SocketException ex)
                        {
                            if (ex.SocketErrorCode != SocketError.TimedOut)
                            {
                                throw;
                            }
                        }

                        DateTime now = DateTime.UtcNow;
                        if (gotNewRemote || (now - lastHandshakeUtc).TotalSeconds >= 2.5)
                        {
                            lastHandshakeUtc = now;
                            string targetSpec = _configuredUdpTarget;
                            if (!string.Equals(lastTargetResolvedFor, targetSpec, StringComparison.Ordinal))
                            {
                                lastTargetResolvedFor = targetSpec;
                                cachedCustomTarget = UdpTargetHelper.ResolveEndpoint(targetSpec);
                            }

                            IPEndPoint activeRemote = (lastRemote != null && (now - lastRemoteUtc).TotalSeconds <= 30.0)
                                ? lastRemote
                                : null;
                            List<IPEndPoint> probeTargets = UdpTargetHelper.BuildProbeTargets(
                                activeRemote,
                                cachedCustomTarget,
                                string.IsNullOrEmpty(targetSpec) && UdpTargetHelper.IsOnElrsApSubnet());

                            if (probeTargets.Count > 0)
                            {
                                byte sysId, compId;
                                _telemetry.GetTargetIds(out sysId, out compId);
                                byte[] hb = MavlinkParser.BuildGcsHeartbeatV1(seq++);
                                byte[] req = MavlinkParser.BuildRequestDataStreamV1(seq++, sysId, compId, 4);
                                for (int i = 0; i < probeTargets.Count; i++)
                                {
                                    SendUdpProbe(udp, probeTargets[i], hb, req);
                                }
                            }
                        }
                    }
                }
                catch (SocketException ex)
                {
                    if (ex.SocketErrorCode == SocketError.AddressAlreadyInUse)
                    {
                        _lastUdpError = "UDP 14550 busy (close Mission Planner UDP 14550 or forward to 14551)";
                    }
                    else
                    {
                        _lastUdpError = "UDP 14550 error: " + ex.Message;
                    }
                    Thread.Sleep(3000);
                }
                catch (Exception ex)
                {
                    _lastUdpError = "UDP 14550 error: " + ex.Message;
                    Thread.Sleep(3000);
                }
                finally
                {
                    if (udp != null) { try { udp.Close(); } catch { } }
                }
            }
        }

        private static void SendUdpProbe(UdpClient udp, IPEndPoint target, byte[] hb, byte[] req)
        {
            if (udp == null || target == null) return;
            try
            {
                udp.Send(hb, hb.Length, target);
                udp.Send(req, req.Length, target);
            }
            catch
            {
            }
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
                RunTcpFallbackHttpServer(token);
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

        private void RunTcpFallbackHttpServer(CancellationToken token)
        {
            TcpListener tcp = null;
            try
            {
                tcp = new TcpListener(IPAddress.Loopback, 18551);
                tcp.Start();
                _tcpFallbackListener = tcp;
            }
            catch
            {
                return;
            }

            while (!token.IsCancellationRequested)
            {
                try
                {
                    TcpClient client = tcp.AcceptTcpClient();
                    Task.Run(delegate { HandleTcpHttpClient(client); });
                }
                catch
                {
                    if (token.IsCancellationRequested) break;
                    Thread.Sleep(500);
                }
            }
            try { tcp.Stop(); } catch { }
        }

        private void HandleTcpHttpClient(TcpClient client)
        {
            try
            {
                client.ReceiveTimeout = 3000;
                client.SendTimeout = 3000;
                using (client)
                using (NetworkStream stream = client.GetStream())
                {
                    byte[] buffer = new byte[65536];
                    int totalRead = 0;
                    int headerEnd = -1;
                    while (totalRead < buffer.Length)
                    {
                        int n = stream.Read(buffer, totalRead, buffer.Length - totalRead);
                        if (n <= 0) break;
                        totalRead += n;
                        string soFar = Encoding.UTF8.GetString(buffer, 0, totalRead);
                        headerEnd = soFar.IndexOf("\r\n\r\n", StringComparison.Ordinal);
                        if (headerEnd >= 0) break;
                    }
                    if (headerEnd < 0) return;

                    string headerText = Encoding.UTF8.GetString(buffer, 0, headerEnd);
                    string[] lines = headerText.Split(new string[] { "\r\n" }, StringSplitOptions.None);
                    if (lines.Length == 0) return;

                    string method;
                    string path;
                    if (!TryParseHttpRequestTarget(lines[0], out method, out path)) return;

                    string origin = null;
                    int contentLength = 0;
                    for (int i = 1; i < lines.Length; i++)
                    {
                        int colon = lines[i].IndexOf(':');
                        if (colon <= 0) continue;
                        string name = lines[i].Substring(0, colon).Trim();
                        string val = lines[i].Substring(colon + 1).Trim();
                        if (string.Equals(name, "Origin", StringComparison.OrdinalIgnoreCase))
                        {
                            origin = val;
                        }
                        else if (string.Equals(name, "Content-Length", StringComparison.OrdinalIgnoreCase))
                        {
                            int parsedLen;
                            if (int.TryParse(val, NumberStyles.Integer, CultureInfo.InvariantCulture, out parsedLen) && parsedLen > 0)
                            {
                                contentLength = Math.Min(parsedLen, 65536);
                            }
                        }
                    }

                    int bodyStart = headerEnd + 4;
                    while (contentLength > 0 && (totalRead - bodyStart) < contentLength && totalRead < buffer.Length)
                    {
                        int n = stream.Read(buffer, totalRead, buffer.Length - totalRead);
                        if (n <= 0) break;
                        totalRead += n;
                    }
                    int bodyBytes = Math.Max(0, Math.Min(contentLength, totalRead - bodyStart));
                    string reqBody = bodyBytes > 0 ? Encoding.UTF8.GetString(buffer, bodyStart, bodyBytes) : "";

                    int statusCode;
                    string jsonBody;
                    ProcessLocalHttpEndpoint(method, path, origin, reqBody, out statusCode, out jsonBody);
                    WriteTcpHttpResponse(stream, statusCode, origin, jsonBody);
                }
            }
            catch
            {
            }
        }

        private static void WriteTcpHttpResponse(NetworkStream stream, int statusCode, string origin, string jsonBody)
        {
            byte[] payload = string.IsNullOrEmpty(jsonBody) ? new byte[0] : Encoding.UTF8.GetBytes(jsonBody);
            string reason = statusCode == 200 ? "OK"
                : (statusCode == 202 ? "Accepted"
                : (statusCode == 204 ? "No Content"
                : (statusCode == 400 ? "Bad Request"
                : (statusCode == 403 ? "Forbidden" : "Not Found"))));
            StringBuilder sb = new StringBuilder();
            sb.Append("HTTP/1.1 ").Append(statusCode).Append(' ').Append(reason).Append("\r\n");
            if (SecurityPolicy.IsAllowedOrigin(origin))
            {
                sb.Append("Access-Control-Allow-Origin: ").Append(origin).Append("\r\n");
                sb.Append("Vary: Origin\r\n");
            }
            sb.Append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n");
            sb.Append("Access-Control-Allow-Headers: Content-Type\r\n");
            sb.Append("Access-Control-Allow-Private-Network: true\r\n");
            if (payload.Length > 0)
            {
                sb.Append("Content-Type: application/json; charset=utf-8\r\n");
            }
            sb.Append("Content-Length: ").Append(payload.Length).Append("\r\n");
            sb.Append("Connection: close\r\n\r\n");
            byte[] headerBytes = Encoding.ASCII.GetBytes(sb.ToString());
            stream.Write(headerBytes, 0, headerBytes.Length);
            if (payload.Length > 0)
            {
                stream.Write(payload, 0, payload.Length);
            }
            stream.Flush();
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

                string path = req.Url != null ? req.Url.AbsolutePath : "/";
                string reqBody = "";
                if (string.Equals(req.HttpMethod, "POST", StringComparison.OrdinalIgnoreCase))
                {
                    using (StreamReader reader = new StreamReader(req.InputStream, Encoding.UTF8))
                    {
                        reqBody = reader.ReadToEnd();
                    }
                }

                int statusCode;
                string jsonBody;
                ProcessLocalHttpEndpoint(req.HttpMethod, path, origin, reqBody, out statusCode, out jsonBody);
                if (statusCode == 204)
                {
                    resp.StatusCode = 204;
                    resp.Close();
                    return;
                }
                WriteJson(resp, statusCode, jsonBody);
            }
            catch
            {
                try { resp.StatusCode = 500; resp.Close(); } catch { }
            }
        }

        private void ProcessLocalHttpEndpoint(string method, string path, string origin, string reqBody, out int statusCode, out string jsonBody)
        {
            if (string.Equals(method, "OPTIONS", StringComparison.OrdinalIgnoreCase))
            {
                statusCode = 204;
                jsonBody = null;
                return;
            }

            bool webStreaming = _isStreaming && _wsConnected;
            if (string.Equals(method, "GET", StringComparison.OrdinalIgnoreCase)
                && string.Equals(path, "/status", StringComparison.OrdinalIgnoreCase))
            {
                statusCode = 200;
                jsonBody = JsonHelper.BuildStatusJson(_telemetry.Snapshot(), webStreaming, _selectedSerialPort, _configuredUdpTarget, ResolveStatusError());
                return;
            }

            if (string.Equals(method, "POST", StringComparison.OrdinalIgnoreCase)
                && string.Equals(path, "/serial", StringComparison.OrdinalIgnoreCase))
            {
                if (!string.IsNullOrEmpty(origin) && !SecurityPolicy.IsAllowedOrigin(origin))
                {
                    statusCode = 403;
                    jsonBody = "{\"error\":\"ORIGIN_FORBIDDEN\"}";
                    return;
                }
                string requestedPort = JsonHelper.ExtractJsonString(reqBody, "port");
                string normalizedPort;
                if (!SerialHelper.TryParsePortName(requestedPort, out normalizedPort))
                {
                    statusCode = 400;
                    jsonBody = "{\"error\":\"INVALID_SERIAL_PORT\"}";
                    return;
                }
                SelectSerialPort(normalizedPort);
                statusCode = 200;
                jsonBody = JsonHelper.BuildStatusJson(_telemetry.Snapshot(), webStreaming, _selectedSerialPort, _configuredUdpTarget, ResolveStatusError());
                return;
            }

            if (string.Equals(method, "POST", StringComparison.OrdinalIgnoreCase)
                && string.Equals(path, "/connect", StringComparison.OrdinalIgnoreCase))
            {
                if (!string.IsNullOrEmpty(origin) && !SecurityPolicy.IsAllowedOrigin(origin))
                {
                    statusCode = 403;
                    jsonBody = "{\"error\":\"ORIGIN_FORBIDDEN\"}";
                    return;
                }
                string ticket = JsonHelper.ExtractJsonString(reqBody, "ticket");
                string wsUrl = JsonHelper.ExtractJsonString(reqBody, "wsUrl");
                string fullWsUri = SecurityPolicy.ValidateAndBuildWsUri(wsUrl, ticket, null);
                if (string.IsNullOrEmpty(fullWsUri))
                {
                    statusCode = 400;
                    jsonBody = "{\"error\":\"INVALID_BRIDGE_REQUEST\"}";
                    return;
                }
                StartStream(wsUrl, ticket);
                statusCode = 202;
                jsonBody = "{\"accepted\":true}";
                return;
            }

            if (string.Equals(method, "POST", StringComparison.OrdinalIgnoreCase)
                && string.Equals(path, "/disconnect", StringComparison.OrdinalIgnoreCase))
            {
                StopStream();
                statusCode = 200;
                jsonBody = "{\"disconnected\":true}";
                return;
            }

            statusCode = 404;
            jsonBody = "{\"error\":\"NOT_FOUND\"}";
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

        internal static bool TryParseHttpRequestTarget(string requestLine, out string method, out string path)
        {
            method = null;
            path = null;
            if (string.IsNullOrEmpty(requestLine)) return false;
            // Use char[] overload so both .NET Framework 4.x and Mono resolve Split(params char[]).
            string[] reqLine = requestLine.Split(new char[] { ' ' });
            if (reqLine.Length < 2) return false;
            method = reqLine[0].Trim();
            string rawTarget = reqLine[1].Trim();
            if (string.IsNullOrEmpty(method) || string.IsNullOrEmpty(rawTarget)) return false;
            int qIdx = rawTarget.IndexOf('?');
            path = qIdx >= 0 ? rawTarget.Substring(0, qIdx) : rawTarget;
            return true;
        }

        internal static string GetQueryParam(string query, string key)
        {
            if (string.IsNullOrEmpty(query)) return null;
            string q = query.StartsWith("?", StringComparison.Ordinal) ? query.Substring(1) : query;
            // Use char[] overload so both .NET Framework 4.x and Mono resolve Split(params char[]).
            string[] pairs = q.Split(new char[] { '&' });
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
                _wsConnected = false;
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
                _wsConnected = false;
                _isStreaming = false;
                _lastConnectionError = null;
            }
        }

        private void StreamWebSocketLoop(string baseWsUrl, string initialTicket, CancellationToken token)
        {
            string resumeToken = null;
            bool usedInitialTicket = false;
            bool sessionEnded = false;
            int consecutiveFailures = 0;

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
                    Uri wsUri = new Uri(connectUri);
                    ws.Options.KeepAliveInterval = TimeSpan.FromSeconds(20);
                    if (SecurityPolicy.IsTailscaleOrLocalHost(wsUri.Host))
                    {
                        try { ws.Options.Proxy = null; } catch { }
                    }
                    ws.ConnectAsync(wsUri, token).GetAwaiter().GetResult();
                    _wsConnected = true;
                    _lastConnectionError = null;
                    consecutiveFailures = 0;
                    ShowBalloon("Connected to SmartDroneInspection", "Streaming live MAVLink telemetry securely over WebSocket.");

                    Task receiveTask = Task.Run(delegate
                    {
                        try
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
                        }
                        catch (Exception recvEx)
                        {
                            if (!token.IsCancellationRequested && !sessionEnded)
                            {
                                _lastConnectionError = recvEx.Message;
                            }
                        }
                    });

                    DateTime lastPing = DateTime.UtcNow;
                    while (ws.State == WebSocketState.Open && !token.IsCancellationRequested && !sessionEnded && !receiveTask.IsCompleted)
                    {
                        TelemetrySnapshot snap = _telemetry.Snapshot();
                        List<DebugStatusEvent> pendingEvents = _telemetry.PeekPendingEvents(25);
                        string frameJson = JsonHelper.BuildTelemetryFrameJson(snap, pendingEvents);
                        byte[] payload = Encoding.UTF8.GetBytes(frameJson);
                        ws.SendAsync(new ArraySegment<byte>(payload), WebSocketMessageType.Text, true, token).GetAwaiter().GetResult();
                        if (pendingEvents.Count > 0)
                        {
                            _telemetry.AckPendingEvents(pendingEvents.Count);
                        }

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
                    _wsConnected = false;
                    if (!token.IsCancellationRequested && !sessionEnded)
                    {
                        consecutiveFailures++;
                        if (SecurityPolicy.IsRejectedWebSocketError(ex))
                        {
                            resumeToken = null;
                            _lastConnectionError = "Web session expired or rejected. Click Open/Pair Bridge in browser.";
                            ShowBalloon("SmartDroneHub Bridge disconnected", "Web session expired or rejected. Click Open/Pair Bridge in the browser.");
                            break;
                        }
                        if (!string.IsNullOrEmpty(resumeToken) && consecutiveFailures >= 30)
                        {
                            resumeToken = null;
                            _lastConnectionError = "Lost connection to web session. Click Open/Pair Bridge in browser.";
                            ShowBalloon("SmartDroneHub Bridge disconnected", "Could not reach the web session. Click Open/Pair Bridge in the browser.");
                            break;
                        }
                        _lastConnectionError = ex.Message;
                        Thread.Sleep(2000);
                    }
                }
                finally
                {
                    _wsConnected = false;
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
                    _wsConnected = false;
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
            if (!string.IsNullOrEmpty(_lastSerialError)) return _lastSerialError;
            return _lastUdpError;
        }

        private void SelectUdpTarget(string rawTarget)
        {
            string normalized;
            if (UdpTargetHelper.TryNormalizeTargetSpec(rawTarget, out normalized))
            {
                _configuredUdpTarget = normalized;
                UdpTargetHelper.SaveTargetSpec(normalized);
            }
        }

        private void RefreshUdpTargetMenu()
        {
            _udpTargetMenuItem.DropDownItems.Clear();

            ToolStripMenuItem autoItem = new ToolStripMenuItem("Auto (Listen 0.0.0.0:14550 + 10.0.0.1 on ELRS AP)");
            autoItem.Checked = string.IsNullOrEmpty(_configuredUdpTarget);
            autoItem.Click += delegate { SelectUdpTarget(null); };
            _udpTargetMenuItem.DropDownItems.Add(autoItem);

            if (!string.IsNullOrEmpty(_configuredUdpTarget))
            {
                ToolStripMenuItem curItem = new ToolStripMenuItem("Current Target: " + _configuredUdpTarget);
                curItem.Checked = true;
                curItem.Enabled = false;
                _udpTargetMenuItem.DropDownItems.Add(curItem);
            }

            ToolStripMenuItem customItem = new ToolStripMenuItem("Set Backpack IP (Hotspot / STA)...");
            customItem.Click += delegate
            {
                string promptVal = ShowInputDialog(
                    "ELRS / Backpack UDP Target",
                    "Enter Backpack IP or host[:port] (default probes 14555 & 14550; leave empty for Auto):",
                    _configuredUdpTarget ?? "");
                if (promptVal != null)
                {
                    string normalized;
                    if (UdpTargetHelper.TryNormalizeTargetSpec(promptVal, out normalized))
                    {
                        _configuredUdpTarget = normalized;
                        UdpTargetHelper.SaveTargetSpec(normalized);
                    }
                    else
                    {
                        MessageBox.Show(
                            "Invalid host/IP. Examples: 10.0.0.1 or 192.168.43.15 or elrs_txb.local:14550",
                            "SmartDroneHub Bridge",
                            MessageBoxButtons.OK,
                            MessageBoxIcon.Warning);
                    }
                }
            };
            _udpTargetMenuItem.DropDownItems.Add(customItem);
        }

        private static string ShowInputDialog(string title, string prompt, string defaultValue)
        {
            Form form = new Form();
            form.Width = 420;
            form.Height = 165;
            form.FormBorderStyle = FormBorderStyle.FixedDialog;
            form.Text = title;
            form.StartPosition = FormStartPosition.CenterScreen;
            form.MaximizeBox = false;
            form.MinimizeBox = false;

            Label lbl = new Label();
            lbl.Left = 14;
            lbl.Top = 14;
            lbl.Width = 376;
            lbl.Height = 34;
            lbl.Text = prompt;

            TextBox txt = new TextBox();
            txt.Left = 14;
            txt.Top = 52;
            txt.Width = 376;
            txt.Text = defaultValue ?? "";

            Button ok = new Button();
            ok.Text = "Save";
            ok.Left = 230;
            ok.Width = 75;
            ok.Top = 86;
            ok.DialogResult = DialogResult.OK;

            Button cancel = new Button();
            cancel.Text = "Cancel";
            cancel.Left = 315;
            cancel.Width = 75;
            cancel.Top = 86;
            cancel.DialogResult = DialogResult.Cancel;

            form.Controls.Add(lbl);
            form.Controls.Add(txt);
            form.Controls.Add(ok);
            form.Controls.Add(cancel);
            form.AcceptButton = ok;
            form.CancelButton = cancel;

            DialogResult result = form.ShowDialog();
            string value = result == DialogResult.OK ? txt.Text : null;
            form.Dispose();
            return value;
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
            bool webActive = _isStreaming && _wsConnected;
            int nextState = (webActive && snap.Connected && !degraded) ? 2 : (snap.Connected ? 1 : 0);
            if (nextState != _lastTrayState)
            {
                _lastTrayState = nextState;
                _trayIcon.Icon = nextState == 2 ? _iconGreen : (nextState == 1 ? _iconAmber : _iconGray);
            }

            _disconnectItem.Enabled = _isStreaming;

            string statusErr = ResolveStatusError();
            if (webActive)
            {
                _statusItem.Text = snap.Connected
                    ? (degraded
                        ? "Status: Weak signal, holding last telemetry (" + (snap.SourceLabel ?? "MAVLink") + ")"
                        : "Status: Streaming live (" + (snap.SourceLabel ?? "MAVLink") + ")")
                    : "Status: Connected to Web, waiting for Drone heartbeat";
            }
            else if (_isStreaming)
            {
                if (!string.IsNullOrEmpty(statusErr))
                {
                    string compact = statusErr.Length > 66 ? statusErr.Substring(0, 63) + "..." : statusErr;
                    _statusItem.Text = "Status: Web error - " + compact;
                }
                else
                {
                    _statusItem.Text = "Status: Connecting to web session...";
                }
            }
            else if (snap.Connected)
            {
                string readyPrefix = degraded
                    ? "Weak drone signal (" + (snap.SourceLabel ?? "MAVLink") + ")"
                    : "Drone ready (" + (snap.SourceLabel ?? "MAVLink") + ")";
                if (!string.IsNullOrEmpty(statusErr))
                {
                    string compact = statusErr.Length > 48 ? statusErr.Substring(0, 45) + "..." : statusErr;
                    _statusItem.Text = "Status: " + readyPrefix + " — " + compact;
                }
                else
                {
                    _statusItem.Text = "Status: " + readyPrefix;
                }
            }
            else if (!string.IsNullOrEmpty(statusErr))
            {
                string compact = statusErr.Length > 72 ? statusErr.Substring(0, 69) + "..." : statusErr;
                _statusItem.Text = "Status: " + compact;
            }
            else
            {
                _statusItem.Text = "Status: Waiting for ELRS (UDP 14550) / MP (14551) / SITL";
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

            string tip = webActive
                ? (degraded ? "SmartDroneHub: Weak Signal" : "SmartDroneHub: Streaming")
                : (_isStreaming
                    ? (!string.IsNullOrEmpty(statusErr) ? "SmartDroneHub: Web Error" : "SmartDroneHub: Connecting...")
                    : (!string.IsNullOrEmpty(statusErr)
                        ? "SmartDroneHub: Web Error"
                        : (snap.Connected ? "SmartDroneHub: Drone Ready" : "SmartDroneHub: Waiting")));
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
            TcpListener tcp = _tcpFallbackListener;
            if (tcp != null)
            {
                try { tcp.Stop(); } catch { }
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
            TcpListener tcp = _tcpFallbackListener;
            if (tcp != null)
            {
                try { tcp.Stop(); } catch { }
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
            if (!SecurityPolicy.IsAllowedOrigin("http://100.76.210.67:3000")) return 14;
            if (!SecurityPolicy.IsAllowedOrigin("https://main.tailnet.ts.net")) return 15;
            if (SecurityPolicy.IsAllowedOrigin("http://100.128.0.1:3000")) return 16;
            if (SecurityPolicy.IsAllowedOrigin("http://100.63.255.254:3000")) return 17;
            string okTailscale = SecurityPolicy.ValidateAndBuildWsUri("ws://100.76.210.67:3000/api/v1/ws/telemetry", "tk-ts", null);
            if (okTailscale != "ws://100.76.210.67:3000/api/v1/ws/telemetry?ticket=tk-ts") return 18;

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

            // Verify REQUEST_DATA_STREAM & GCS HEARTBEAT packet length & headers + parser ignore
            byte[] req = MavlinkParser.BuildRequestDataStreamV1(0, 1, 1, 4);
            if (req.Length != 14 || req[0] != 0xFE || req[5] != 66) return 30;
            byte[] builtGcsHb = MavlinkParser.BuildGcsHeartbeatV1(1);
            if (builtGcsHb.Length != 17 || builtGcsHb[0] != 0xFE || builtGcsHb[5] != 0) return 45;
            TelemetryState gcsIgnoreState = new TelemetryState();
            parser.Feed(builtGcsHb, builtGcsHb.Length, delegate(MavlinkMessage m) { gcsIgnoreState.Apply(m, "UDP:14550"); });
            if (gcsIgnoreState.Snapshot().Connected) return 46;

            // Validate UDP target spec parsing
            string normTarget;
            if (!UdpTargetHelper.TryNormalizeTargetSpec("192.168.43.15", out normTarget) || normTarget != "192.168.43.15:14550") return 47;
            if (!UdpTargetHelper.TryNormalizeTargetSpec("elrs_txb.local:14551", out normTarget) || normTarget != "elrs_txb.local:14551") return 48;
            if (UdpTargetHelper.TryNormalizeTargetSpec("bad host!", out normTarget)) return 49;

            // Validate ELRS TX Backpack UDP 14555 probe target selection
            List<IPEndPoint> coldElrs = UdpTargetHelper.BuildProbeTargets(null, null, true);
            if (coldElrs.Count != 2 || coldElrs[0].Port != 14555 || coldElrs[1].Port != 14550 || coldElrs[0].Address.ToString() != "10.0.0.1") return 60;
            if (UdpTargetHelper.BuildProbeTargets(null, null, false).Count != 0) return 61;
            List<IPEndPoint> warmElrs = UdpTargetHelper.BuildProbeTargets(new IPEndPoint(IPAddress.Parse("10.0.0.1"), 14555), null, true);
            if (warmElrs.Count != 1 || warmElrs[0].Port != 14555) return 62;
            List<IPEndPoint> coldCustomDefault = UdpTargetHelper.BuildProbeTargets(null, new IPEndPoint(IPAddress.Parse("192.168.1.50"), 14550), false);
            if (coldCustomDefault.Count != 2 || coldCustomDefault[0].Port != 14555 || coldCustomDefault[1].Port != 14550) return 63;
            List<IPEndPoint> coldCustomExplicit = UdpTargetHelper.BuildProbeTargets(null, new IPEndPoint(IPAddress.Parse("192.168.1.50"), 14560), false);
            if (coldCustomExplicit.Count != 1 || coldCustomExplicit[0].Port != 14560) return 64;
            List<IPEndPoint> switchedTarget = UdpTargetHelper.BuildProbeTargets(
                new IPEndPoint(IPAddress.Parse("10.0.0.1"), 14555),
                new IPEndPoint(IPAddress.Parse("10.0.0.1"), 14560),
                false);
            if (switchedTarget.Count != 2 || switchedTarget[1].Port != 14560) return 65;

            // Validate extended debug MAVLink messages (SYS_STATUS V/A, GPS HDOP, ATTITUDE, RC_CHANNELS, SERVO_OUTPUT_RAW, EKF_STATUS_REPORT, VIBRATION, STATUSTEXT)
            TelemetryState dbgState = new TelemetryState();
            byte[] dbgHb = new byte[] { 0xFE, 9, 0, 1, 1, 0, 5, 0, 0, 0, 2, 3, 209, 4, 3, 0, 0 }; // LOITER armed
            parser.Feed(dbgHb, dbgHb.Length, delegate(MavlinkMessage m) { dbgState.Apply(m, "UDP:14550 (10.0.0.1)"); });

            byte[] dbgSys = new byte[31];
            Array.Copy(BitConverter.GetBytes((ushort)24150), 0, dbgSys, 14, 2); // 24.15V
            Array.Copy(BitConverter.GetBytes((short)1820), 0, dbgSys, 16, 2);  // 18.20A
            dbgSys[30] = 85;
            dbgState.Apply(new MavlinkMessage(1, 1, 1, dbgSys), "UDP:14550");

            byte[] dbgGps = new byte[30];
            Array.Copy(BitConverter.GetBytes((ushort)65), 0, dbgGps, 20, 2); // 0.65 HDOP
            Array.Copy(BitConverter.GetBytes((ushort)95), 0, dbgGps, 22, 2); // 0.95 VDOP
            dbgGps[28] = 3;
            dbgGps[29] = 24;
            dbgState.Apply(new MavlinkMessage(1, 1, 24, dbgGps), "UDP:14550");

            byte[] dbgAtt = new byte[28];
            Array.Copy(BitConverter.GetBytes(-0.08726646f), 0, dbgAtt, 4, 4);  // -5.0 deg roll
            Array.Copy(BitConverter.GetBytes(0.034906585f), 0, dbgAtt, 8, 4);  // +2.0 deg pitch
            Array.Copy(BitConverter.GetBytes(1.5707964f), 0, dbgAtt, 12, 4);   // +90.0 deg yaw
            dbgState.Apply(new MavlinkMessage(1, 1, 30, dbgAtt), "UDP:14550");

            byte[] dbgRc = new byte[42];
            Array.Copy(BitConverter.GetBytes((ushort)1482), 0, dbgRc, 4, 2);
            Array.Copy(BitConverter.GetBytes((ushort)1504), 0, dbgRc, 6, 2);
            Array.Copy(BitConverter.GetBytes((ushort)1520), 0, dbgRc, 8, 2);
            Array.Copy(BitConverter.GetBytes((ushort)1496), 0, dbgRc, 10, 2);
            Array.Copy(BitConverter.GetBytes((ushort)2000), 0, dbgRc, 12, 2);
            Array.Copy(BitConverter.GetBytes((ushort)999), 0, dbgRc, 18, 2);
            dbgRc[41] = 98;
            dbgState.Apply(new MavlinkMessage(1, 1, 65, dbgRc), "UDP:14550");

            byte[] dbgServo = new byte[21];
            Array.Copy(BitConverter.GetBytes((ushort)1320), 0, dbgServo, 8, 2);  // servo3
            Array.Copy(BitConverter.GetBytes((ushort)1345), 0, dbgServo, 10, 2); // servo4
            Array.Copy(BitConverter.GetBytes((ushort)1280), 0, dbgServo, 12, 2); // servo5
            Array.Copy(BitConverter.GetBytes((ushort)1295), 0, dbgServo, 14, 2); // servo6
            dbgState.Apply(new MavlinkMessage(1, 1, 36, dbgServo), "UDP:14550");

            byte[] dbgEkf = new byte[22];
            Array.Copy(BitConverter.GetBytes(0.04f), 0, dbgEkf, 0, 4);
            Array.Copy(BitConverter.GetBytes(0.12f), 0, dbgEkf, 4, 4);
            Array.Copy(BitConverter.GetBytes(0.05f), 0, dbgEkf, 8, 4);
            Array.Copy(BitConverter.GetBytes(0.62f), 0, dbgEkf, 12, 4);
            Array.Copy(BitConverter.GetBytes((ushort)831), 0, dbgEkf, 20, 2);
            dbgState.Apply(new MavlinkMessage(1, 1, 193, dbgEkf), "UDP:14550");

            byte[] dbgVibe = new byte[32];
            Array.Copy(BitConverter.GetBytes(12.5f), 0, dbgVibe, 8, 4);
            Array.Copy(BitConverter.GetBytes(15.2f), 0, dbgVibe, 12, 4);
            Array.Copy(BitConverter.GetBytes(38.4f), 0, dbgVibe, 16, 4);
            Array.Copy(BitConverter.GetBytes((uint)3), 0, dbgVibe, 24, 4); // clip1=3
            dbgState.Apply(new MavlinkMessage(1, 1, 241, dbgVibe), "UDP:14550");

            byte[] msgBytes = Encoding.ASCII.GetBytes("PreArm: Compass not calibrated");
            byte[] dbgStatus = new byte[1 + msgBytes.Length];
            dbgStatus[0] = 4; // WARNING
            Array.Copy(msgBytes, 0, dbgStatus, 1, msgBytes.Length);
            dbgState.Apply(new MavlinkMessage(1, 1, 253, dbgStatus), "UDP:14550");

            byte[] dbgRadio = new byte[9];
            Array.Copy(BitConverter.GetBytes((ushort)3), 0, dbgRadio, 0, 2); // rxerrors=3
            dbgRadio[4] = 192; // rssi=192
            dbgRadio[5] = 185; // remrssi=185
            dbgRadio[6] = 88;  // txbuf=88%
            dbgState.Apply(new MavlinkMessage(255, 68, 109, dbgRadio), "UDP:14550");

            byte[] dbgPower = new byte[6];
            Array.Copy(BitConverter.GetBytes((ushort)4920), 0, dbgPower, 0, 2); // Vcc=4.92V
            dbgState.Apply(new MavlinkMessage(1, 1, 125, dbgPower), "UDP:14550");

            TelemetrySnapshot dbgSnap = dbgState.Snapshot();
            if (!dbgSnap.BatteryVoltageV.HasValue || Math.Abs(dbgSnap.BatteryVoltageV.Value - 24.15) > 0.01) return 50;
            if (!dbgSnap.Hdop.HasValue || Math.Abs(dbgSnap.Hdop.Value - 0.65) > 0.01) return 51;
            if (!dbgSnap.RollDeg.HasValue || Math.Abs(dbgSnap.RollDeg.Value + 5.0) > 0.2) return 52;
            if (dbgSnap.RcChannels == null || dbgSnap.RcChannels[0] != 1482 || dbgSnap.RcRssi != 98) return 53;
            if (dbgSnap.ServoOutputs == null || dbgSnap.ServoOutputs[2] != 1320) return 54;
            if (!dbgSnap.VibrationZ.HasValue || Math.Abs(dbgSnap.VibrationZ.Value - 38.4) > 0.1 || dbgSnap.Clipping1 != 3) return 55;
            if (!dbgSnap.EkfCompassVariance.HasValue || Math.Abs(dbgSnap.EkfCompassVariance.Value - 0.62) > 0.01 || dbgSnap.EkfFlags != 831) return 56;
            if (!dbgSnap.BoardVoltageV.HasValue || Math.Abs(dbgSnap.BoardVoltageV.Value - 4.92) > 0.01) return 66;
            if (dbgSnap.RadioRssi != 192 || dbgSnap.RadioRemRssi != 185 || dbgSnap.RadioTxBuf != 88 || dbgSnap.RadioRxErrors != 3) return 67;
            List<DebugStatusEvent> evs = dbgState.PeekPendingEvents(10);
            if (evs.Count != 1 || evs[0].Text != "PreArm: Compass not calibrated" || evs[0].Severity != "WARNING") return 57;
            string dbgJson = JsonHelper.BuildTelemetryFrameJson(dbgSnap, evs);
            if (!dbgJson.Contains("\"debug\":{") || !dbgJson.Contains("\"PreArm: Compass not calibrated\"") || !dbgJson.Contains("\"boardVoltageV\":4.92") || !dbgJson.Contains("\"radioTxBuf\":88")) return 58;
            dbgState.AckPendingEvents(evs.Count);
            if (dbgState.PeekPendingEvents(10).Count != 0) return 59;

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

            if (!SecurityPolicy.IsRejectedWebSocketError(new Exception("The server returned status code '401' when status code '101' was expected."))) return 68;
            if (!SecurityPolicy.IsRejectedWebSocketError(new Exception("The remote server returned an error: (403) Forbidden."))) return 70;
            if (SecurityPolicy.IsRejectedWebSocketError(new TimeoutException("Timed out after 4000ms"))) return 69;

            // 8. Validate deep-link query parsing & TCP HTTP fallback request-line parsing (.NET 4.x compatibility)
            Uri deepLinkUri = new Uri("smartdronehub://connect?ticket=tk-deep&wsUrl=ws%3A%2F%2F100.76.210.67%3A3000%2Fapi%2Fv1%2Fws%2Ftelemetry");
            if (BridgeApplicationContext.GetQueryParam(deepLinkUri.Query, "ticket") != "tk-deep") return 71;
            if (BridgeApplicationContext.GetQueryParam(deepLinkUri.Query, "wsUrl") != "ws://100.76.210.67:3000/api/v1/ws/telemetry") return 72;
            string reqMethod;
            string reqPath;
            if (!BridgeApplicationContext.TryParseHttpRequestTarget("POST /connect?foo=1 HTTP/1.1", out reqMethod, out reqPath)
                || reqMethod != "POST"
                || reqPath != "/connect") return 73;

            Console.WriteLine("SELF_TEST_OK");
            return 0;
        }
    }
}
