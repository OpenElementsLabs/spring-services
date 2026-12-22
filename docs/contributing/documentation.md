# Documentation

This site is built with [Zensical](https://zensical.org) from the Markdown files in `docs/` and
published to GitHub Pages.

## Preview locally

Zensical needs Python 3.11 or newer. Install the pinned version into a virtual environment and
start the preview server from the repository root:

```bash
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements-docs.txt
zensical serve
```

The site is served at <http://localhost:8000> and reloads when you save a file. `zensical build --clean` writes the static site to `site/`, which is ignored by Git.

## Where things live

| File                         | Purpose                                                           |
| ---------------------------- | ----------------------------------------------------------------- |
| `zensical.toml`              | Site configuration: navigation, theme, Markdown extensions        |
| `requirements-docs.txt`      | The pinned Zensical version, used locally and in CI               |
| `.github/workflows/docs.yml` | Builds the site on pull requests; builds and deploys it on `main` |
| `docs/`                      | The pages                                                         |

`docs/specs/`, `docs/ideas/` and `docs/TODO.md` are internal development material and are excluded
from the site through `exclude_docs` in `zensical.toml`.

## Adding a page

1. Create the Markdown file in the matching folder: `docs/core/` for features of
    `spring-services-core`, `docs/modules/` for an optional module.
1. Add it to `nav` in `zensical.toml`. A page that is not in `nav` is still built, but readers can
    only reach it through links.
1. For a new module, also add a row to the module table on the [home page](../index.md) and its
    properties to the [configuration overview](../getting-started/configuration.md).

Upgrade guides are the exception: they are not listed in `nav` one by one. Add a row to
[the upgrade guide index](../releases/index.md) instead.

## Writing style

- Write for developers who use the library in their own application. Explain what a feature does,
    how to turn it on, how to call it, and what to watch out for. Design history belongs in the
    specifications, not here.
- Take property names, defaults and method signatures from the code, not from memory, and keep
    Java examples compilable.
- Use admonitions (`!!! note`, `!!! warning`, `!!! tip`) only for real pitfalls.
- Link between pages with relative `.md` paths.

## Publishing

The `docs.yml` workflow deploys on every push to `main`. GitHub Pages must be configured once to
publish from GitHub Actions: **Settings → Pages → Build and deployment → Source: GitHub Actions**.
