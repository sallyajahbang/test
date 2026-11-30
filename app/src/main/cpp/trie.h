#pragma once

#include <cstddef>
#include <memory>
#include <string>
#include <unordered_map>
#include <vector>

// Prefix trie untuk autocomplete tag dari cache lokal (tag hasil post + riwayat pencarian).
class TagTrie {
public:
    // Menambah kata dengan bobot. Bobot yang sama ditambahkan jika kata sudah ada.
    void insert(const std::string& word, int weight);

    // Mengembalikan maksimal `limit` kata yang berawalan `prefix`,
    // diurutkan dari bobot tertinggi, lalu alfabetis.
    std::vector<std::string> suggest(const std::string& prefix, std::size_t limit) const;

private:
    struct Node {
        std::unordered_map<char, std::unique_ptr<Node>> children;
        bool isWord = false;
        int weight = 0;
        std::string word;
    };

    Node root_;
};
