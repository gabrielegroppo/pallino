# What's new

What Pallino Web says of itself after an update, on its page *What's new*: the newest first. It is not the CHANGELOG, which
has everything (in Italian): here a line is short, says what one can do now, and is under the part of the app it is about,
whose icon the page knows (`PART_ICONS`, in `src/lib/ui/news`). The versions are the server's, which it comes out with:
`scripts/release.sh start` gives `[Unreleased]` its number, and wants a line there first when the web app has changed. The
same format as Android's (`android/app/src/main/assets/whats-new.md`), read by the same code (`core/`, `ReleaseNotes.kt`).

## [Unreleased]

### Spaces
- Only spaces of your own can be merged: one that someone shares with you stays theirs.
- Before moving everything to a shared space, Pallino tells you who would see it.
- In a space someone shares with you, you can move only what you made; the owner can move anything.

## [0.31.0] - 2026-12-31

### On your phone
- Pallino looks like the Android app: the same titles, colours, spaces and sheets.
- Notes are cards in two columns, each with the day it was written.
- What is more than a month away waits under Later.

### Backup
- A backup has the pictures of your notes in it.
- Pallino makes one by itself every day: put back one of the last 7 from Profile.

### Spaces
- Two spaces with the same name, made apart on two devices, can become one.

### Profile
- Put a photo in place of your initials.

### Reminders
- They come on a phone too while Pallino is open, and a tap opens the task right there.

## [0.30.0] - 2026-12-31

### Tasks
- Two people can change the same task: both changes stay.
- If you both changed its title, date or person, you choose which one stays.

## [0.29.0] - 2026-12-27

### Pallino Cloud
- A ring around your initials says if you are connected.
