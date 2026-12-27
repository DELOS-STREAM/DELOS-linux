#!/usr/bin/env python3
"""A mock settings portal: owns org.freedesktop.portal.Desktop on the session bus and answers Read as xdg-desktop-portal does.

Commands on stdin, one per line: `scheme N` (sets it and emits SettingChanged), `none` (no such setting), `hang` (answers nothing),
`quit`. Prints `ready` once it owns the name and `ok` after each command.
"""
import sys
import threading

from gi.repository import Gio, GLib

XML = """<node><interface name="org.freedesktop.portal.Settings">
<method name="Read"><arg type="s" direction="in"/><arg type="s" direction="in"/><arg type="v" direction="out"/></method>
<signal name="SettingChanged"><arg type="s"/><arg type="s"/><arg type="v"/></signal>
</interface></node>"""
PATH = '/org/freedesktop/portal/desktop'
NAME = 'org.freedesktop.portal.Settings'
KEY = ('org.freedesktop.appearance', 'color-scheme')
state = {'scheme': int(sys.argv[1]), 'hang': False}
loop = GLib.MainLoop()
bus = Gio.bus_get_sync(Gio.BusType.SESSION)


def call(_connection, _sender, _path, _interface, _method, arguments, invocation):
    if state['hang']:
        return
    if arguments.unpack() != KEY or state['scheme'] is None:
        invocation.return_dbus_error('org.freedesktop.portal.Error.NotFound', 'Requested setting not found')
    else:
        # Read's value lies in two variants
        invocation.return_value(GLib.Variant('(v)', (GLib.Variant('v', GLib.Variant('u', state['scheme'])),)))


def command(line):
    word, *rest = line.split()
    if word == 'scheme':
        state.update(scheme=int(rest[0]), hang=False)
        bus.emit_signal(None, PATH, NAME, 'SettingChanged', GLib.Variant('(ssv)', (*KEY, GLib.Variant('u', state['scheme']))))
        # Another setting of the same namespace, and one of another, must not be taken for it
        bus.emit_signal(None, PATH, NAME, 'SettingChanged', GLib.Variant('(ssv)', (KEY[0], 'contrast', GLib.Variant('u', 1))))
        bus.emit_signal(None, PATH, NAME, 'SettingChanged', GLib.Variant('(ssv)', ('org.example', KEY[1], GLib.Variant('u', 1))))
    elif word == 'none':
        state['scheme'] = None
    elif word == 'hang':
        state['hang'] = True
    elif word == 'quit':
        loop.quit()
    bus.flush_sync()
    print('ok', flush=True)


def commands():
    for line in sys.stdin:
        GLib.idle_add(command, line.strip())
    GLib.idle_add(loop.quit)


bus.register_object(PATH, Gio.DBusNodeInfo.new_for_xml(XML).interfaces[0], call, None, None)
Gio.bus_own_name_on_connection(bus, 'org.freedesktop.portal.Desktop', Gio.BusNameOwnerFlags.DO_NOT_QUEUE,
                               lambda *_: print('ready', flush=True), lambda *_: loop.quit())
threading.Thread(target=commands, daemon=True).start()
loop.run()
