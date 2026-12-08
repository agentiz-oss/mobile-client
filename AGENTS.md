# mobile-client — notes for agents

## Neighbouring branches and worktrees are merged, not forgotten

Work here is done by several sessions at once, each in its own branch or worktree, and finished work
has repeatedly stayed behind in them — committed but never pushed, or pushed to a branch nobody
merged. So **at the start of a piece of work and again before every push to `main`**:

1. Look at everything that is not in `origin/main` yet:
   - `git fetch origin && git worktree list`
   - `git branch -a --no-merged origin/main`
   - `git log --oneline origin/main..main` (a local `main` ahead of the remote)
   - the same in the parent repository (agentiz), whose `mobile-client` submodule pin is part of it.
2. Try to merge each of them into `main` (cherry-pick or rebase onto `origin/main` in a separate
   worktree, never by resetting somebody's checkout), build (`./gradlew :screens:compileKotlinDesktop`
   at least) and push together with your own work.
3. What does not merge cleanly, does not build, or is **uncommitted** work of another session: do not
   drop it, do not commit it for them — list it in your report (branch/worktree, commits, why it was
   left) so a person decides.
4. After pushing here, bump the `mobile-client` submodule pin in agentiz to the new `main`.
