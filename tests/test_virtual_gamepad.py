"""Exercise the actual Android writer and native event-read hook on temporary nodes."""
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

MAIN = Path(__file__).resolve().parents[1] / 'app/src/main'


class VirtualGamepad(unittest.TestCase):
    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'requires JDK')
    def test_complete_frame_and_reset(self):
        src = MAIN / 'java/com/winlator/cmod/inputcontrols'
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            (root / 'Log.java').write_text("""
package android.util;
public class Log {
    public static void i(String tag, String message) {}
    public static void e(String tag, String message) { throw new AssertionError(message); }
}
""")
            (root / 'Probe.java').write_text("""
import com.winlator.cmod.inputcontrols.*;
import java.nio.*;
import java.nio.file.*;
class Probe {
    public static void main(String[] args) throws Exception {
        GamepadState s = new GamepadState();
        s.buttons = 1023;
        s.thumbLX = s.thumbLY = s.thumbRX = s.thumbRY = s.triggerL = s.triggerR = 1;
        s.dpad[0] = s.dpad[1] = true;
        FakeInputWriter writer = new FakeInputWriter(args[0], 0);
        writer.writeGamepadState(s);
        writer.writeGamepadState(s);
        writer.reset();
        writer.close();
        byte[] bytes = Files.readAllBytes(Paths.get(args[0], "event0"));
        if (bytes.length != 2 * 29 * 24) throw new AssertionError(bytes.length);
        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 58; i++) {
            int type = data.getShort(i * 24 + 16);
            if ((type == 0) != (i % 29 == 28)) throw new AssertionError(i);
            if (i >= 29 && type != 4 && data.getInt(i * 24 + 20) != 0) throw new AssertionError(i);
        }
    }
}
""")
            subprocess.run(['javac', '-d', root, root/'Log.java', root/'Probe.java',
                            src/'FakeInputWriter.java', src/'GamepadState.java'], check=True)
            subprocess.run(['java', '-cp', root, 'Probe', root], check=True)

    @unittest.skipUnless(shutil.which('clang++'), 'requires clang++')
    def test_empty_is_not_disconnect(self):
        source = (MAIN / 'cpp/winlator/fakeinput.cpp').read_text()
        hook = source[source.index('EXPORT ssize_t read('):source.index('static void check_ff_event(', source.index('EXPORT ssize_t read('))]
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            (root/'probe.cpp').write_text("""
#include <unistd.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <cerrno>
#include <cassert>
#include <poll.h>
#include <map>
#include <dlfcn.h>
std::map<int,int> controller_map;
int (*my_fstat)(int,struct stat*) = fstat;
bool stop_flag = false;
void setup_signal_handler() {}
""" + hook.replace('EXPORT ssize_t read(', 'ssize_t probe(') + """
int main() {
    int fd = open("event0", O_CREAT|O_RDONLY|O_NONBLOCK, 0600);
    assert(fd >= 0);
    controller_map[fd] = 0;
    char c;
    assert(probe(fd, &c, 0) == 0);
    assert(probe(fd, &c, 1) == -1 && errno == EAGAIN);
    int out = open("event0", O_WRONLY);
    assert(write(out, "A", 1) == 1);
    assert(probe(fd, &c, 1) == 1 && c == 'A');
    assert(probe(fd, &c, 1) == -1 && errno == EAGAIN);
    unlink("event0");
    assert(probe(fd, &c, 1) == -1 && errno == ENODEV);
}
""")
            subprocess.run(['clang++', 'probe.cpp', '-ldl', '-o', 'probe'], cwd=root, check=True)
            subprocess.run([root/'probe'], cwd=root, check=True, timeout=5)
