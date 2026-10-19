package com.example.data.ssh

import com.example.theme.RainglowTheme

class LocalDemoShell(
    private val onOutput: (String) -> Unit,
    private val currentTheme: () -> RainglowTheme
) {
    private val lineBuffer = StringBuilder()
    private var prompt = "kitty@android:~$ "

    val virtualFiles = mutableMapOf(
        "/home/kitty/welcome.txt" to """
            Welcome to KittySSH Terminal!
            Kitty Terminal Protocol v0.49.2 Active.
            Hardware accelerated GPU rendering enabled.
            Try typing:
              rainglow-test  - Display active Rainglow palette swatches
              kitty-test     - Test Kitty undercurls and keyboard enhancements
              neofetch       - Display system & client telemetry
              ls             - List directory contents
              help           - Show list of shell commands
        """.trimIndent(),
        "/home/kitty/server.py" to """
            # Remote Python Worker script
            import time
            import os

            def main():
                print(f"KittySSH Worker running on {os.uname().nodename}")
                for i in range(5):
                    time.sleep(1)
                    print(f"Processing batch #{i+1}...")
                print("All tasks completed successfully!")

            if __name__ == '__main__':
                main()
        """.trimIndent(),
        "/etc/nginx/nginx.conf" to """
            events { worker_connections 1024; }
            http {
                server {
                    listen 80;
                    server_name localhost;
                    location / {
                        proxy_pass http://127.0.0.1:8080;
                        proxy_set_header Host ${'$'}host;
                    }
                }
            }
        """.trimIndent()
    )

    fun start() {
        val banner = """
            [1;36m┌──────────────────────────────────────────────────────────┐[0m
            [1;36m│[0m  [1;35m🐱 KittySSH Terminal v0.49.2[0m                             [1;36m│[0m
            [1;36m│[0m  [33mRainglow Theme Engine[0m • [32mHardware Accelerated Rendering[0m [1;36m│[0m
            [1;36m└──────────────────────────────────────────────────────────┘[0m
            [2mConnected to local sandbox. Type 'help' for commands.[0m

        """.trimIndent()
        onOutput(banner + "\r\n" + prompt)
    }

    fun handleInput(text: String) {
        for (c in text) {
            when (c) {
                '\r', '\n' -> {
                    onOutput("\r\n")
                    val cmd = lineBuffer.toString().trim()
                    lineBuffer.setLength(0)
                    executeCommand(cmd)
                    onOutput("\r\n" + prompt)
                }
                '\b', '\u007F' -> {
                    if (lineBuffer.isNotEmpty()) {
                        lineBuffer.deleteCharAt(lineBuffer.length - 1)
                        onOutput("\b \b")
                    }
                }
                else -> {
                    lineBuffer.append(c)
                    onOutput(c.toString())
                }
            }
        }
    }

    private fun executeCommand(cmd: String) {
        val parts = cmd.split(" ").filter { it.isNotEmpty() }
        if (parts.isEmpty()) return

        when (parts[0]) {
            "help" -> {
                onOutput("""
                    [1;33mAvailable Commands:[0m
                      [1;36mrainglow-test[0m - Display Rainglow palette test
                      [1;36mkitty-test[0m    - Test Kitty Protocol v0.49.2 features
                      [1;36mneofetch[0m      - System information
                      [1;36muname -a[0m      - Kernel & OS details
                      [1;36mls[0m            - List files
                      [1;36mcat <file>[0m    - View file contents
                      [1;36mtop[0m           - Show running processes
                      [1;36mdate[0m          - Show current timestamp
                      [1;36mecho <text>[0m   - Print text
                      [1;36mclear[0m         - Clear terminal screen
                """.trimIndent())
            }
            "rainglow-test" -> {
                val theme = currentTheme()
                onOutput("[1;37mActive Rainglow Theme: [1;35m${theme.name}[0m\r\n\r\n")
                onOutput("Standard Colors:\r\n")
                for (i in 0..7) {
                    onOutput("[4${i}m  [0m ")
                }
                onOutput("\r\nBright Colors:\r\n")
                for (i in 0..7) {
                    onOutput("[10${i}m  [0m ")
                }
                onOutput("\r\n\r\n24-bit TrueColor Spectrum:\r\n")
                for (r in 0..255 step 32) {
                    for (g in 0..255 step 32) {
                        onOutput("[48;2;$r;$g;200m [0m")
                    }
                }
            }
            "kitty-test" -> {
                onOutput("""
                    [1;32m=== Kitty Terminal Protocol v0.49.2 Verification ===[0m
                    • Kitty Keyboard Protocol: [1;34mProgressive Enhancement Ready[0m
                    • Extended Undercurl Test: [4:3mThis text has a Kitty curly undercurl![0m
                    • Strikethrough Test:      [9mThis text is strikethrough[0m
                    • Inverse Rendition:       [7mInverse Colors Highlighted[0m
                    • TrueColor Support:       [38;2;255;105;180mHotPink [38;2;0;255;255mCyan [38;2;255;215;0mGold[0m
                    • Frame Buffer:            [1;33mGPU Hardware Accelerated Surface[0m
                """.trimIndent())
            }
            "neofetch" -> {
                onOutput("""
                    [1;36m       /\_/\      [1;35mkitty@android[0m
                    [1;36m      ( o.o )     [0m-------------
                    [1;36m       > ^ <      [1;33mOS:[0m Android 14 (Linux aarch64)
                    [1;36m      /|   |\     [1;33mHost:[0m KittySSH Mobile Terminal
                    [1;36m     (_|___|_)    [1;33mKernel:[0m 6.1.75-android-kitty
                    [1;36m                  [1;33mTerminal:[0m Kitty v0.49.2 (Hardware Accelerated)
                    [1;36m                  [1;33mTheme:[0m ${currentTheme().name} (Rainglow)
                    [1;36m                  [1;33mMemory:[0m 1842MiB / 8192MiB
                """.trimIndent())
            }
            "uname" -> {
                onOutput("Linux kitty-android 6.1.75-aarch64 #1 SMP PREEMPT KittySSH GNU/Linux")
            }
            "ls" -> {
                onOutput("[1;34mserver.py[0m   [1;32mwelcome.txt[0m   [1;34mnginx.conf[0m")
            }
            "cat" -> {
                val filename = parts.getOrNull(1)
                if (filename == null) {
                    onOutput("cat: missing operand")
                } else {
                    val matching = virtualFiles.entries.find { it.key.endsWith(filename) }
                    if (matching != null) {
                        onOutput(matching.value)
                    } else {
                        onOutput("cat: $filename: No such file or directory")
                    }
                }
            }
            "top" -> {
                onOutput("""
                    top - 10:24:00 up 4 days,  1 user,  load average: 0.12, 0.08, 0.05
                    Tasks: 184 total,   1 running, 183 sleeping,   0 stopped
                    %Cpu(s):  2.4 us,  1.1 sy,  0.0 ni, 96.2 id,  0.3 wa
                    PID USER      PR  NI    VIRT    RES    SHR S  %CPU  %MEM     TIME+ COMMAND
                    101 root      20   0  128.4m  14.2m   8.1m S   1.8   0.2   0:04.12 sshd
                    204 kitty     20   0   42.1m   8.4m   4.2m S   0.6   0.1   0:01.88 bash
                    312 system    20   0  512.0m  64.0m  32.0m S   0.3   0.8   2:14.30 surfaceflinger
                """.trimIndent())
            }
            "date" -> {
                onOutput(java.util.Date().toString())
            }
            "echo" -> {
                onOutput(parts.drop(1).joinToString(" "))
            }
            "clear" -> {
                onOutput("\u001b[2J\u001b[H")
            }
            else -> {
                onOutput("bash: ${parts[0]}: command not found")
            }
        }
    }
}
