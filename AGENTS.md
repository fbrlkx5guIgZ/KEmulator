# Engineering workflow requirements

## Workspace boundaries

- Do not create or write files outside the project root unless the user has explicitly approved the exact external location and purpose.
- Create a directory inside the project only when its separation is required by the build system, runtime layout, test isolation, or an established project convention. Prefer existing directories for all other work.

## Change verification and demonstration

- Every behavior change or feature addition must be verified with the narrowest relevant automated test, build, or focused runtime check.
- Do not report a change as complete when its required verification has failed or was not run. State any verification limitation explicitly.
- After verification succeeds, if the changed behavior has an executable GUI path, close any stale instance of this project's application, launch the newly verified build, and present the running GUI to the user for inspection.
- GUI demonstration is complete only when the application window is open, foregrounded, and visibly available to the user. A background process or an unverified launch attempt does not satisfy this requirement.
- If launching, foregrounding, or visibly presenting the GUI is blocked by sandboxing, operating-system permissions, or tool access, request the minimum necessary permission and retry the demonstration before reporting completion.
- Limit instance management to processes that can be positively identified as belonging to this project. Do not terminate unrelated Java processes.

## Version control

- After a feature or behavior change passes its required verification, create a Git commit automatically.
- Define commits by cohesive user-visible behavior or engineering intent. Include the implementation, directly related tests, and necessary documentation in the same commit.
- Do not split commits by file, implementation step, or incidental edit. Do not combine unrelated features in one commit.
- Use concise imperative commit messages that describe the completed behavior.
- Do not commit generated output, local runtime state, credentials, or unrelated pre-existing changes.
