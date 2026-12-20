package org.example.vo;

import java.util.List;
import java.util.Set;

public record UserLibrary(Set<Integer> allOwnedAppIds, List<OwnedGame> topPlayed) { }
