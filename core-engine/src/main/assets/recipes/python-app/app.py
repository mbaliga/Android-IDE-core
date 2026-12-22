"""A tiny app that uses one native-extension package (MarkupSafe has an optional C speedup)."""
from markupsafe import Markup, escape


def render(name: str) -> str:
    return str(Markup("<p>Hello, {}!</p>").format(name))


if __name__ == "__main__":
    print(render("<Fonebrew & friends>"))
