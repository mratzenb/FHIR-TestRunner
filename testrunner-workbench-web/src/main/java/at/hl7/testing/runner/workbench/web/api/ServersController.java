package at.hl7.testing.runner.workbench.web.api;

import at.hl7.testing.runner.workbench.server.ServerCheck;
import at.hl7.testing.runner.workbench.server.ServerProfiles;
import at.hl7.testing.runner.workbench.workspace.ServerProfile;
import jakarta.annotation.Nonnull;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/** Server profiles (ADR-0030, ADR-0032): list, create, change, delete, and {@code check}. */
@RestController
@RequestMapping("/api/v1/servers")
class ServersController {

    private final ServerProfiles servers;

    ServersController(@Nonnull ServerProfiles servers) {
        this.servers = servers;
    }

    @GetMapping
    @Nonnull
    List<ServerProfile> list() {
        return servers.list();
    }

    @PostMapping
    @Nonnull
    ResponseEntity<ServerProfile> create(@RequestBody @Nonnull ServerProfile profile) {
        ServerProfile created = servers.create(profile);
        return ResponseEntity.created(URI.create("/api/v1/servers/" + created.id())).body(created);
    }

    @GetMapping("/{id}")
    @Nonnull
    ServerProfile get(@PathVariable @Nonnull String id) {
        return servers.get(id);
    }

    @PutMapping("/{id}")
    @Nonnull
    ServerProfile update(@PathVariable @Nonnull String id, @RequestBody @Nonnull ServerProfile profile) {
        return servers.update(id, profile);
    }

    @DeleteMapping("/{id}")
    @Nonnull
    ResponseEntity<Void> delete(@PathVariable @Nonnull String id) {
        servers.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/check")
    @Nonnull
    ServerCheck check(@PathVariable @Nonnull String id) {
        return servers.check(id);
    }
}
