# Dumbdroid parental controls

Used for restricting apps and app installation.

## Navigation

The main page lists app blocks, internet controls, app installation, and PIN setup
in four rows, each with an icon followed by its
title, using the system Settings theme, row spacing, and focus highlight.
Use d-pad Up/Down to move, center/Enter to open a page, and Back to return to
the same row. Navigation does not wrap at either end. The list scrolls when needed
on smaller displays or with larger text.

All pages and dialogs share the system Settings theme, including the window,
status bar, navigation bar, text, and controls. System light/dark mode applies
throughout; navigating between pages does not switch back to a different theme.

App installation contains the combined Play Store and installation restriction;
its page shows only a title and labeled switch. Enabling the switch first asks
for confirmation that blocking installation also blocks app updates. Disabling
it applies immediately. Play Store is excluded from the app-blocking grid.
App blocks uses a four-column
drawer with app names under the icons. Clicking an app or pressing d-pad center
opens a titleless choice of Block temporarily and Block permanently. Temporary
blocking applies immediately; permanent blocking opens the existing factory-reset
warning for confirmation. For temporarily blocked apps, the first choice becomes
Unblock and also applies immediately. Their icons and labels retain normal color,
with a centered padlock extending halfway above the icon. Permanently blocked
icons are desaturated and faded, with gray labels and no badge. Permanent blocks
cannot be undone through this UI; selecting one shows the existing explanation.
PIN setup manages the optional PIN protecting all four pages.

## Internet controls MVP

One optional PIN protects the whole App Blocker: app restrictions, Private DNS,
and internet sharing. Without a PIN, all controls remain usable. Setting, changing,
or removing the PIN never changes restrictions already in force. Only the system
user can configure the device-wide internet settings.

Internet controls starts with a Settings-style Blocked websites row, followed by
AdGuard Family DNS and Disable hotspot switches. Enabling DNS first explains the
AdGuard Family service; Save and enable uses `family.adguard-dns.com`. Custom DNS
opens a separate hostname dialog. An active custom provider is labelled Custom DNS.
To select another provider, turn the DNS switch off and enable it again.
The original nullable DNS mode/hostname is saved before the first change, preserved
through provider edits, and restored on disable. Failed changes retain this snapshot
for retry. An unreachable strict resolver may stop internet access. AdGuard Family
is not a distracting-site denylist; app-specific DNS/proxies can bypass system DNS.

Blocked websites opens a separate checklist with an Add website button above it.
Adding blocks immediately and places the new website at the top. Newest-first
order is saved across reopening and restarting the app; existing rows retain their
relative order. Clicking a checkbox opens the same titleless temporary/permanent
choice as the app grid, without changing its state until an action is chosen.
The first action becomes Unblock for a temporary block, keeping the address for
reuse. Choosing permanent blocking opens a factory-reset warning; confirming
replaces the checkbox with its gray, crossed-out name. There are no separate
action icons. Permanent entries cannot be unchecked or removed in
App Blocker, including after restarting the app. Read-only rows remain focusable
for d-pad scrolling. The list accepts up to 256 unique domain names,
including subdomains, and applies independently of the external DNS provider.
The resolver's existing `blocked_domains` file remains authoritative for checked
states. An atomic inventory in the app's no-backup directory remembers unchecked
addresses; existing blocks are merged into the list without rewriting them on load.
Permanent markers are stored atomically in that same inventory (`!` before the
domain); old inventories remain readable. Enforcement is verified before marking
an entry permanent. If the resolver list loses a permanent entry, the controller
restores it before presenting the list or accepting further edits. These locks
protect normal App Blocker edits, not root access or clearing app data.
On first use or upgrade, the list gains unchecked starter addresses for Facebook,
Instagram, LinkedIn, Pinterest, Reddit, Snapchat, TikTok, X/Twitter, and YouTube.
An initialization marker is saved atomically with the inventory, so removed
suggestions stay removed, even after clearing the entire list. Existing checked
addresses retain their state, and suggestions never change DNS enforcement.
Save failures reload actual state instead of claiming a change succeeded.
The hotspot switch retains the existing restriction on Wi-Fi, USB, and Bluetooth
internet sharing.

DNS and tethering use Android 14 permission-based device policies owned by this
package, matching app visibility. Private DNS uses `addUserRestrictionGlobally`
(the restriction is global-only); tethering uses `addUserRestriction(null, ...)`
for the system user, preserving its previous scope. Clearing removes only this
package's policy. Writes verify the caller's own restriction and effective enforcement. No device-owner enrollment is required. The existing
platform-signed system UID supplies the required permissions.

Standard Settings recognizes these policy-owned restrictions; no Settings patch
is required. A Private DNS dialog opened before the restriction is enabled can
still save afterward. This edge case is accepted to keep the implementation small.

Android persists DNS and tethering restrictions across reboot; no boot receiver or
reapplication is needed. The DNS restoration snapshot is excluded from cloud backup
and device transfer. Firmware updates must preserve app data. Permanent locking,
app-data clearing, and factory-reset prevention are outside this MVP.

Installation blocking still controls the system/base flag directly, matching the
existing unknown-sources control. Independent device/profile-owner restrictions
remain effective.
Installation blocking also blocks app updates; temporarily allow installation to
update apps. Review already-installed browsers and VPNs during parental setup.

Run `bash tests/run-internet-policy-tests.sh` with `KOTLINC` set, Kotlin on PATH, or
an Android build environment. Host tests cover restoration, provider edits, failures,
platform state and secondary-user rejection. Live filtering,
Settings enforcement, hotspot shutdown, and firmware upgrades need device checks.

Run `bash tests/run-website-blocklist-tests.sh` for checklist import, persistence,
normalization, duplicate/limit handling, ordering, permanent locks, legacy inventory
decoding, and injected storage failures.

App visibility is managed through `DevicePolicyManager.setApplicationHidden(null, ...)`
using the existing platform-signed system UID. The app does not register as a device
owner, profile owner, or delegate. This implementation requires Android 14's policy
state APIs and fails closed when access to them is unavailable.

Each edit checks this app's policy entry, the resolved policy for the current user,
and the actual hidden flag. A successful unblock removes App Blocker's restriction;
another controller's block can still keep the app hidden, which the UI reports.
The API's Boolean return alone is insufficient to verify these outcomes.

Existing blocks are not migrated on startup or on opening the UI. When a user
unblocks a legacy package whose hidden flag is true while policy resolves to false,
App Blocker first adopts that block with a verified true policy, then sets false.
This forces enforcement despite the policy engine's unchanged-value shortcut.
Only the package being edited is touched. If verification fails, one policy write
tries to preserve the pre-operation visibility, and the result is checked again.
There is no fallback to direct PackageManager hiding. Batch operations stop on
failure, and restriction preferences are committed only after a verified policy
result. PIN protection is unchanged. Play Store's placeholder and unknown-sources control remain separate
from its hidden policy; their failures are reported separately.

This prevents new App Blocker writes from silently diverging from policy. It is
not a framework boot-loop recovery patch and does not repair untouched legacy
state or prevent another direct PackageManager caller from creating a mismatch.

## Validation

Run the host policy tests from the Android source root:

```sh
bash packages/apps/DumbdroidAdmin/tests/run-policy-tests.sh
```

Build with the normal platform environment (`m DumbdroidAdmin`). Host tests model
Boolean policy resolution, unchanged-value enforcement, legacy repair, and injected
failures. They do not verify Binder authorization or the device's policy exemptions.

Before rollout, test the built platform-signed APK on a disposable test device:

1. Without supervision, block/unblock Clock and Play Store. Inspect
   `adb shell dumpsys device_policy` and `adb shell dumpsys package <package>`.
   Confirm a distinct App Blocker policy entry for the current user and that the
   resolved value agrees with `hidden=` after every change.
2. With Family Link active, repeat these edits in both controller orders. When
   another controller still blocks an app, removing App Blocker's restriction
   must leave its own value false, show the explanation, and preserve the other
   controller's entry. Verify Play Store's hiding policy is accepted on this image.
3. Upgrade with legacy soft and permanent blocks. Opening the UI must leave
   policy and package state unchanged. Editing a legacy soft block must reconcile
   only that package, including the cached-false/hidden-true unblocking case.
4. Check PIN protection, permanent-block confirmation and inability to unblock,
   D-pad navigation, and Play Store's placeholder and installation controls.
5. After confirming policy/visibility agreement, reboot with supervision and
   blocked apps, then repeat after unblocking. Capture `AppBlockerPolicy` logs for
   failures. Reboot and authorization checks are required device validation;
   passing host tests alone does not establish rollout readiness.
