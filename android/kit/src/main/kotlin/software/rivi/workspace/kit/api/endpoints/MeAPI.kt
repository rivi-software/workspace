package software.rivi.workspace.kit.api.endpoints

import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.models.Me

/** `GET /me`: the person, their counts, labels, preferences and colleagues. */
public suspend fun WorkspaceClient.me(): Me = get("/me")
