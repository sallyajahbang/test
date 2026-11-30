#include "trie.h"

#include <algorithm>
#include <functional>
#include <utility>

void TagTrie::insert(const std::string& word, int weight) {
    if (word.empty()) return;

    Node* node = &root_;
    for (char c : word) {
        auto& child = node->children[c];
        if (!child) child = std::make_unique<Node>();
        node = child.get();
    }

    if (!node->isWord) {
        node->isWord = true;
        node->word = word;
    }
    node->weight += weight;
}

std::vector<std::string> TagTrie::suggest(const std::string& prefix, std::size_t limit) const {
    const Node* node = &root_;
    for (char c : prefix) {
        auto it = node->children.find(c);
        if (it == node->children.end()) return {};
        node = it->second.get();
    }

    std::vector<std::pair<int, std::string>> hits;
    std::function<void(const Node*)> collect = [&](const Node* n) {
        if (n->isWord) hits.emplace_back(n->weight, n->word);
        for (const auto& kv : n->children) collect(kv.second.get());
    };
    collect(node);

    std::sort(hits.begin(), hits.end(), [](const auto& a, const auto& b) {
        if (a.first != b.first) return a.first > b.first;
        return a.second < b.second;
    });

    std::vector<std::string> out;
    out.reserve(std::min(limit, hits.size()));
    for (std::size_t i = 0; i < hits.size() && i < limit; ++i) {
        out.push_back(hits[i].second);
    }
    return out;
}
