---
name: after-a-release
description: When a GitHub release is published, writes in Pallino what changed in plain words and adds the tasks for afterwards. Use when a release is published, or once a day.
---
A release came out: help me tell people about it and not forget what comes after.

If a release started this run, work on that one. Otherwise look for releases published in the last 24 hours; if there are none, stop.

## My settings
- Space: the one I work in; project: the one with the repository's name, if there is one
- After each release: tell the users, check the error reports, answer the issues it fixes

## Steps
1. Read the release's text, the pull requests in it and the issues they close.
2. If a note with this version in the title is already there, stop.
3. Create a note “[Project] [version]”: what is new for those who use it, in plain words and without commit names; what was fixed; what needs attention when updating.
4. Add a task for each line of “After each release”, linked to the note: today for telling the users, tomorrow for the error reports, within 3 days for the issues.
5. Answer with a text of three sentences, ready to be posted.

## Limits
- Don't publish, comment or close anything.
- Write only what the release really contains. If a pull request isn't clear, leave it out and tell me.
