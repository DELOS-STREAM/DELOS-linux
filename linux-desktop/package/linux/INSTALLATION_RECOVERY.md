# Portable installation validation and recovery

The portable installer stages a complete application beside
`$HOME/.local/opt/delos-linux`. Before replacing the current application it checks
executable launcher/runtime helpers, runs the candidate's native dependency
checker when present, and runs `--process-builder-smoke` through its bundled Java.
A failed check leaves the current application, desktop entry and rollback pointer
intact. Stale JARs cannot survive an exchange of whole directories.

An existing installation is exchanged atomically with the staged directory using
Linux `renameat2(RENAME_EXCHANGE)`. Python 3 and flock are required. If the
filesystem cannot exchange directories, the upgrade fails with the existing
installation retained. No system configuration or package installation is needed.
A running DELOS refuses an installation or a rollback, except the one that started it:
DELOS's own update and the installer window run from the installed bundle themselves,
keep their open files over the exchange, and the new DELOS starts after it. Installer,
rollback and portable removal share a nonblocking lock; a concurrent operation is refused.

The previous complete application remains in a version directory. Its location
is recorded by `delos-linux.rollback`. A recovery receipt restores the prior
application, desktop entry and rollback pointer after a failed commit or SIGTERM.
After SIGKILL a complete application remains, and the next helper invocation
recovers an interrupted transaction before proceeding. This is process-interruption
recovery, not a guarantee against power loss or filesystem corruption.

## Rollback

The identical helper is retained outside the application, so rollback does not
depend on a helper bundled in an older version. Run either command:

```sh
bash delos-installer.sh --yes --mode portable --rollback
bash "$HOME/.local/opt/delos-linux.recovery.sh" --no-steam --rollback
```

Rollback validates the retained bundle before exchanging it. Running rollback
again exchanges the two versions again. Keep the version directory and helper;
do not remove them during troubleshooting. Only one previous version is kept: once
an upgrade or rollback is committed, every other version directory is deleted. The
shared native cache is quarantined so each version extracts its own native
libraries; only the newest quarantined cache is kept. Settings and pairing data are
never copied or removed by an upgrade or rollback. Uninstalling (`uninstall-user.sh`
or `delos-installer.sh --uninstall`) also removes the retained version, the rollback
link, the recovery helper, an unfinished transaction, the lock file and the
quarantined native caches, and keeps the upstream PSN sign-out behavior.

## Preview and other package formats

Stable portable installs use `delos-linux`, its launcher and desktop entry. Existing
`delos-linux-preview` installations and entries are preserved separately, without
automatic conversion or deletion. Stable portable rollback exchanges stable
versions only; a retained preview can still be launched from its original entry.

Arch and Flatpak package names, stable Flatpak identity and branch, and Steam
shortcut updates retain the upstream implementation. Portable rollback never
calls those package managers. Preview and stable Flatpak app data remain separate;
this helper does not import settings or pairing material between sandbox identities.
Use a retained verified package for Arch/Flatpak rollback.

## Focused verification

```sh
python3 -m unittest discover -s tools/linux -p test_install_user.py -v
bash tools/linux/test-delos-installer.sh
```

The transaction fixtures isolate child-process HOME/XDG directories and stub
desktop/package-manager commands. Seventeen tests cover runtime/native rejection,
copy and desktop-commit failures, SIGTERM/SIGKILL recovery, the commit cleanup
boundary, retained-helper rollback, lock conflicts, stable package names, XDG
launchers, preview coexistence and data preservation. The existing 49 installer
checks retain Steam shortcut, Kishi, option and stable Flatpak behavior.
These checks do not establish real packaged Java/native compatibility, physical
installation, Steam registration or gameplay acceptance.
