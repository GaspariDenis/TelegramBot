package org.example.vo;

import java.util.ArrayList;

public record UserLibrary(ArrayList<Integer> appIds, ArrayList<OwnedGame> topPlayed) { }
