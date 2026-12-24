# LunaBoard

An iPad-style keyboard for phones and tablets, imported from [Focus098xdd/LunaBoard](https://github.com/Focus098xdd/LunaBoard) (commit `4790cad`). How to use it and how to add a language: see that README.

`io.github.focus098xdd.lunaboard` keeps its upstream package, so upstream changes still apply. Differences here:

- Its settings screen (`MainActivity`, `IosSwitch`) is a page in Luna Settings instead (`SettingsActivity.buildBoard`). The keyboard's settings button opens it through the `BoardSettings` alias in mainapp's manifest.
- It doesn't learn words in fields that ask keyboards not to, such as private browser tabs.
- The emoji panel is as tall as the keys (upstream it could fill the screen).
- Learned words are left out of backups (`backup_rules.xml`, `data_extraction_rules.xml`). **A new language with its own word list needs its `learned_words_<code>.xml` there.**
