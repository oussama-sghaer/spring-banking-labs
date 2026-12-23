# Way of working

The same routine for every lab, small or big. It is how most teams work, so after a few weeks it is a habit.

**The idea:** `main` is always green. Work happens on a branch, and comes back through a pull request.

## The routine

The example is L03. Change the names for your lab. Run everything in the root of the repository.

```powershell
# 1. Start from the newest main
git switch main
git pull

# 2. Make a branch for this lab
git switch -c feat/l03-kafka

# 3. Run the checks BEFORE you write code. They are red, and tell you where to start
./gradlew :L03-kafka:test

# 4. Write a small part, and run the checks again. Repeat until one more is green

# 5. Look at what you changed
git status
git diff

# 6. Commit only your own files. Never "git add ."
git add labs/L03-kafka/src labs/L03-kafka/build.gradle.kts
git commit -m "feat(L03): publish payment events"

# 7. Send the branch to GitHub
git push -u origin feat/l03-kafka
```

Then, in the browser:

8. GitHub shows a button, *Compare & pull request*. Click on it and create the pull request.
9. Open the tab *Files changed*, and read your own code as if somebody else wrote it. You will find something.
10. Look at the pipeline at the bottom of the page. Red? Repair, commit, `git push`. The pull request updates itself.
11. Everything is green: *Merge pull request*, and *Delete branch*.

Back on your PC:

```powershell
# 12. Take the merged code, and delete the old branch here too
git switch main
git pull
git branch -d feat/l03-kafka
```

Repeat steps 4 to 7 as often as you like. **Commit when one thing works**, and push at least at the end of each day.

## Names

| Kind of work | Branch | Commit |
|---|---|---|
| New code | `feat/l03-kafka` | `feat(L03): publish payment events` |
| Repair | `fix/l03-wrong-key` | `fix(L03): use the account as message key` |
| Pipeline, build, settings | `chore/l01-ci` | `chore(L01): add the GitHub Actions workflow` |
| Results, README | `docs/l03-results` | `docs(L03): add my measurements` |

A good commit message completes the sentence "If you apply this commit, it will ...".

## When you change a pipeline file

You cannot run a pipeline with a unit test. Use these checks, from fast to slow:

| | Check | Finds |
|---|---|---|
| 1 | Your editor, while you type | Wrong keys and indentation |
| 2 | `actionlint` (below) | Mistakes that GitHub would refuse |
| 3 | Push the branch and open the pull request | Everything, because it really runs |

`actionlint` runs in Docker, so there is nothing to install. It prints nothing when all is good:

```powershell
docker run --rm -v "${PWD}:/repo" -w /repo rhysd/actionlint:1.7.12 -color
```

For GitLab, use the pipeline editor on its web page. For Jenkins, use *Replay* on a build.

## When the pipeline is red

1. Open the red job, then the first red step, then the **first** error in it.
2. Run the same command on your PC.
3. Red there too: it is your code. Green there: look for a difference between the two computers.

`./gradlew: Permission denied` means that Git does not know that the file is a program. Repair it once:

```powershell
# Nothing else may be staged (check with "git status")
git update-index --chmod=+x gradlew
git commit -m "chore: make gradlew executable"
```

## Your pipeline grows with you

L01 gives you a pipeline for L01 only. When a lab is finished, add its build to a workflow in the same pull
request. Then a later change cannot break it without you noticing.
