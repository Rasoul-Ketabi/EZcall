# EZcall project instructions

## Workspace and Git

- On the owner's Windows workspace, `G:\ezcall\applications` is the application repository and `G:\ezcall\designs` holds editable design sources and exported publication graphics. Keep additional local application worktrees in `applications/.worktrees/<branch>`. Keep historical checkouts and retained build artifacts in `applications/.local-archive`. Exclude `/.worktrees/` and `/.local-archive/` from the main checkout with the repository's local Git excludes.
- Use short, descriptive branch names without a `codex/` prefix or any reference to Codex. Use the same names locally and on GitHub. Reuse an existing checkout when possible and use a worktree when parallel work needs its own checkout.
- Before removing a worktree, check its tracked changes, untracked and ignored files, and whether its intended changes are in the target branch. Preserve local changes and any artifacts that are still needed.

## Graphic design and Telegram

- Use Meem (میم) for Persian text and DM Sans for English text in design assets. Apply both fonts to their respective text in bilingual designs. These font choices apply only to graphic design deliverables. Application and website UI typography follows its own project conventions.
- For an EZcall Telegram publication, first design the post image in VectorCraft. Save the editable `.vectorcraft` source and exported image under `G:\ezcall\designs`, then use that export in the Telegram post. If VectorCraft or a required design font is unavailable, report the blocker.
- ImageGen is optional for supporting artwork such as a transparent cutout. When used, bring the asset into VectorCraft and complete the publication graphic there. Continue in VectorCraft if ImageGen is unavailable.

## Mobile app interfaces

- Both Android apps, Sender and Receiver, must follow Material Design throughout. Use Material components and patterns for navigation, controls, dialogs, typography, color, and interaction states.
- The iPhone app must follow Apple's iOS design conventions using native SwiftUI components and patterns for navigation, controls, sheets, lists, and system interactions.
- Apply these standards when designing, implementing, and reviewing mobile UI. For UI changes, check the affected screens for platform conventions and accessibility.

## Release integration

- Start release integration from the current `origin/main`. Inventory local and GitHub branches and any uncommitted work. Track each approved change through its source commit or local diff, how it entered the release, and its verification. Account for duplicates and dependencies before integrating.
- Integrate the approved changes on a release branch, resolve conflicts and verify the combined result. Run the relevant Android and iOS checks and record any device tests still pending. Use a pull request into `main` and build releases from the verified commit on `main` or a tag on that commit.
