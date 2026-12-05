package backtool.service;

import java.util.ArrayList;
import java.util.List;

public class KnowledgeGroup {

    public String name;
    public List<KnowledgeItem> items = new ArrayList<>();

    public KnowledgeGroup() {
    }

    public KnowledgeGroup(String name) {
        this.name = name;
    }
}
