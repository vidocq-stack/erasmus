# Building Erasmus: a Jakarta Bean Validation implementation, one prompt at a time

*A first-person account of how this project came together — the tooling, the false starts,
and the implementation work — kept here for new contributors, or anyone curious how it came
together. Written in a blog-ish style rather than as formal docs; may still turn into an
actual blog post at some point. Split into one file per milestone (or milestone group) so
each post stays a readable size — new posts get added as new milestones land.*

*Last updated: 2026-12-10.*

## Posts

1. [Kicking off Erasmus: from an empty reactor to a working validator](doc/making-of/01-kicking-off-erasmus.md) —
   the tooling detour, GPG/CLA/governance, cloning the workspace, the first two prompts, and
   milestones M0 (scaffolding) + M1 (the first 6 built-in constraints, and three real gotchas).
2. [M2: the full built-in constraint set, message interpolation, and custom constraints](doc/making-of/02-full-constraint-set-and-interpolation.md) —
   the remaining 15 built-in constraints, locale-aware message bundles, a homegrown EL-subset
   evaluator, and custom constraint authoring (composed constraints, `@ReportAsSingleViolation`).
3. [Migrating the whole workspace from Codeberg to Codefloe](doc/making-of/03-migrating-to-codefloe.md) —
   an infrastructure story, not a milestone: SSH keys, `mani.yaml`, and repointing all 20
   Vidocq repositories to the new host.
4. [M3: cascaded validation, groups, and `@GroupSequence`](doc/making-of/04-cascading-and-groups.md) —
   `@Valid` cascading with cycle detection, group filtering and inheritance, group-sequence
   short-circuiting, and making all of it compose with M2's composed constraints.
5. [The TCK drives the plan: two issues, the official TCK on every commit, and a new M3.5](doc/making-of/05-the-tck-drives-the-plan.md) —
   making Erasmus visible on a class path (and proving it on OpenLiberty), running the
   official TCK as a ratchet on every commit, and the plan change it led to.
6. [M3.5, lot 1: the built-in constraints the TCK found missing](doc/making-of/06-m35-lot1-the-built-ins-the-tck-found-missing.md) —
   `E-001` fixed, a validator for `@Null`, primitive arrays, every temporal type of the spec,
   and exceptions wrapped as the spec's exception model asks: 135 → 165 TCK tests.
