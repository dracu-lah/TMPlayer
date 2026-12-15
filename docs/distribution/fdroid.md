# F-Droid: metadata and the Donate field

Draft, nothing submitted (user approves the copy first). The F-Droid build is `-PtmFdroid=true`;
`-PtmSupport` defaults to `on` there (the optional support links, no billing).

## Text

`fastlane/metadata/android/en-US/full_description.txt` is the master (under 4,000 characters). It
says "Free. Optional support for the developer (Buy Me a Coffee, GitHub Sponsors, UPI) unlocks
nothing." and names Telegram's sponsored messages (Telegram API terms 3.2). It keeps "unofficial,
not affiliated with Telegram". Never write "no donations" or "non-commercial".

## The Donate lines in the fdroiddata YAML (for the submission merge request)

```yaml
Donate: https://buymeacoffee.com/nevil.dev
GitHubSponsors: dracu-lah
```

`Donate:` is a plain URL field in the F-Droid build metadata; `GitHubSponsors:` takes the user name
(<https://f-droid.org/docs/Build_Metadata_Reference/>, checked 2026-12-15; confirm the field names
against the current reference when the merge request is written). The app also links the same
pages from its support surfaces, so the metadata and the app agree.

## Anti-features

Optional support links are not an anti-feature. Telegram's sponsored messages are network content
the app shows for Telegram's terms; the F-Droid anti-feature list is checked in the submission.
