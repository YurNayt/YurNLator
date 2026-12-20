"""Compile once per analysis. Preserve file order for ties on the same line."""
import re
from collections import defaultdict


class RuleIndex:
    def __init__(self, rules):
        self.buckets = defaultdict(list)
        self.cache = {}
        for order, rule in enumerate(rules):
            regex = (re.compile(rule["pattern"], re.I).search
                     if rule.get("match", "regex") == "regex" else None)
            needles = tuple(x.lower() for x in rule.get("prefilter", ()))
            if regex is None:
                needles = (rule["pattern"].lower(),)
            exclude = tuple(x.lower() for x in rule.get("exclude", ()))
            levels = frozenset(rule.get("levels", ()))
            channels = frozenset(c.lower() for c in rule.get("channels", ()))
            entry = (order, levels, needles, exclude, regex, rule)
            for source in rule.get("sources") or (None,):
                for channel in channels or (None,):
                    self.buckets[source, channel].append(entry)

    def candidates(self, source, channel, level):
        key = source, channel, level
        if key not in self.cache:
            found = []
            for s in (source, None):
                for c in ((channel, None) if channel else (None,)):
                    found.extend(self.buckets.get((s, c), ()))
            self.cache[key] = [row[2:] for row in sorted(found) if not row[1] or level in row[1]]
        return self.cache[key]

    def match(self, row, channel, text):
        return self.filter(self.candidates(row.source, channel, row.level), row.message, text)

    @staticmethod
    def filter(candidates, message, text):
        matches = []
        for needles, exclude, search, rule in candidates:
            if needles:
                for word in needles:
                    if word in text:
                        break
                else:
                    continue
            if exclude and any(x in text for x in exclude):
                continue
            if search is None or search(message):
                matches.append(rule)
        return matches
