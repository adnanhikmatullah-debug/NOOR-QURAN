# Adding hadith books to Noor and putting them on GitHub

Everything below works the same way for every book: **build the folder with Java → check it on your computer → upload the folder to GitHub → GitHub Pages shows it.**

## What you have

```
your-repo/
├── index.html                    ← the site (your combo.html, renamed)
├── .nojekyll                     ← tells GitHub Pages to serve files as they are
├── tools/
│   └── HadithBuilder.java        ← builds hadith folders
└── hadith/                       ← created by the tool (does not exist yet)
    ├── collections.json          ← the shelf (the tool keeps it up to date)
    ├── bukhari/
    │   ├── index.json            ← list of books (chapters)
    │   └── b1-1.json, b1-2.json …← the hadith, 150 per file
    ├── muslim/ …
    └── abudawud/ …
```

Books you can build: `bukhari muslim abudawud tirmidhi nasai ibnmajah malik nawawi qudsi dehlawi`.
Each one has Arabic, English and Bangla (Bangla only where the open dataset has it; otherwise the page shows English).

---

## Part 1 — Build the hadith folders on your computer

1. **Install Java 11 or newer** (Java 17 or 21 is fine). Check it:
   ```
   java -version
   ```
   If you see "command not found", install a free JDK (for example Temurin from adoptium.net), then open a **new** terminal window.

2. **Open a terminal in your project folder** (the folder that contains `index.html` and `tools`).
   - Windows: open the folder in File Explorer, click the address bar, type `cmd`, press Enter.
   - Mac / Linux: open Terminal and `cd` into the folder.

3. **See what is available:**
   ```
   java tools/HadithBuilder.java list
   ```
   (On Windows you can also write `java tools\HadithBuilder.java list`.)

4. **Build one book first, to test:**
   ```
   java tools/HadithBuilder.java muslim
   ```
   You will see lines like `download ara-muslim.min.json`, then `OK … hadith, … books, … files`.
   It needs the internet and may take a minute. If a download fails it retries on its own and uses a second mirror.

5. **Build the rest** (one at a time, or several together, or all):
   ```
   java tools/HadithBuilder.java bukhari abudawud tirmidhi
   java tools/HadithBuilder.java all
   ```
   Running a book again simply rebuilds that book.

6. **Check it on your computer before uploading.** Opening `index.html` by double-click will **not** load hadith (browsers block that). Start a tiny local server instead:
   ```
   python -m http.server 8000
   ```
   (Mac/Linux may need `python3`.) Then open http://localhost:8000 → **Hadith**. You should see one cover per book you built. Press `Ctrl+C` in the terminal to stop the server.
   No Python? In VS Code install the **Live Server** extension and click **Go Live**.

---

## Part 2 — Put the folder on GitHub

### Method A — Git commands (recommended; works for any number of files)

The web upload page accepts only about 100 files at a time, and the big books create more than that, so use Git for the hadith folders.

1. **Create a GitHub account** at github.com if you do not have one, and **install Git** (git-scm.com).

2. **Create the repository:** on GitHub click **+ → New repository**. Name it (for example `noor`), choose **Public** (free GitHub Pages needs public unless you have a paid plan), leave "Add a README" **unchecked**, click **Create repository**.

3. **Tell Git who you are** (once per computer):
   ```
   git config --global user.name "Your Name"
   git config --global user.email "you@example.com"
   ```

4. **In your project folder**, run these one by one (replace `YOUR-USERNAME` and `noor`):
   ```
   git init
   git add .
   git commit -m "Noor site with hadith library"
   git branch -M main
   git remote add origin https://github.com/YOUR-USERNAME/noor.git
   git push -u origin main
   ```
   When asked to sign in, use your GitHub login in the browser window that opens (or a Personal Access Token as the password if it asks for one).

5. **Refresh the repository page.** You should see `index.html`, `tools`, and `hadith`.

### Method B — GitHub Desktop (no commands)

1. Install **GitHub Desktop** and sign in.
2. **File → Add local repository…** → choose your project folder → if it says it is not a repository, click **create a repository**.
3. Type a summary ("Add hadith library"), click **Commit to main**, then **Publish repository** (keep it Public).

### Method C — Browser upload (only for small additions)

Repository page → **Add file → Upload files** → drag the `hadith` folder in → **Commit changes**. This works for a small book such as `nawawi`, `qudsi` or `dehlawi`, but not for the large ones (100-file limit per upload).

---

## Part 3 — Turn the site on (GitHub Pages)

1. In your repository click **Settings → Pages** (left menu).
2. Under **Build and deployment → Source** choose **Deploy from a branch**.
3. Branch: **main**, folder: **/ (root)**, click **Save**.
4. Wait 1–2 minutes and refresh the Pages screen. It shows your address:
   `https://YOUR-USERNAME.github.io/noor/`
5. Open it → **Hadith**. Hard-refresh (`Ctrl+Shift+R`) if you see an older version.

---

## Part 4 — Adding another book later (the routine)

```
java tools/HadithBuilder.java tirmidhi
git add hadith
git commit -m "Add Jami at-Tirmidhi"
git push
```
Wait a minute for GitHub Pages to update. The new cover appears on the shelf by itself, because the tool adds it to `hadith/collections.json`.

To change a cover's colour or name, edit that book's entry in `hadith/collections.json` (`accent`, `name`, `ar`, `author`, `era`). The tool will not overwrite those values when you rebuild.

---

## Troubleshooting

| What you see | What to do |
|---|---|
| Only **Featured Hadith** on the shelf | The `hadith` folder is missing or in the wrong place. It must sit next to `index.html`, and the name must be lowercase `hadith` (GitHub Pages is case-sensitive). |
| "… isn't on this site yet" | `hadith/<id>/index.json` is missing. Build that book again and push. |
| "Couldn't load this part" | Connection problem, or a file was not pushed. Run `git status` to see if anything is left uncommitted. |
| Works on GitHub but not when double-clicking `index.html` | Normal. Use `python -m http.server` (Part 1, step 6). |
| Old content after an update | Hard-refresh, or wait a minute for Pages to finish deploying (Repository → **Actions** tab shows progress). |
| `HadithBuilder` says "no edition could be downloaded" | Check your internet, or the book name. If a network blocks the CDN, download `ara-<id>.json`, `eng-<id>.json`, `ben-<id>.json` from the `fawazahmed0/hadith-api` repository (folder `editions`) into one folder and run `java tools/HadithBuilder.java <id> --source thatfolder`. |
| "java is not recognized" | Java is not installed or the terminal was opened before installing. Install a JDK and open a new terminal. |

## Good to know

- The text comes from an open hadith dataset and can differ slightly from printed editions. Every hadith card has a **sunnah.com** link so readers can verify wording and numbering.
- Gradings (Sahih / Hasan / Da'if) appear on cards when the dataset provides them, mainly for the four Sunan books and Tirmidhi. Use `--no-grades` to leave them out.
- Options: `--out DIR` (another output folder), `--source DIR` (read local files), `--langs ara,eng` (skip Bangla).
