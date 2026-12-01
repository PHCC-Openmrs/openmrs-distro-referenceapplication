/**
 * Multi-word search for the report tables. The typed text is split into words, and every word
 * must match a *different* word somewhere in the row's searchable text (in any order, across any
 * of the fields). Matching the whole phrase against one field at a time would make "amal hasan"
 * or "o o o" find nothing, because first/middle/family names are stored as separate fields.
 *
 * How a single search word matches a word in the row:
 *  - digits (national ID, phone) match anywhere inside it, so "1734" finds "921981734";
 *  - words of 3+ characters match anywhere inside it, so Arabic names with attached prefixes
 *    still match ("حكر" finds "الحكر");
 *  - shorter words only match its start. Otherwise a one-letter search like "i" would match any
 *    row containing that letter anywhere (e.g. "Deir Al-Balah"), i.e. almost every row.
 *
 * Each search word uses up the row word it matched, so "i i i" needs three row words starting
 * with "i" rather than matching the single letter three times.
 */

const MIN_SUBSTRING_WORD_LENGTH = 3;

/** Lower-cased words of `text`, split on anything that is not a letter, mark or digit. */
export function tokenize(text: string | null | undefined): Array<string> {
  if (!text) {
    return [];
  }
  return text
    .toLowerCase()
    .split(/[^\p{L}\p{M}\p{N}]+/u)
    .filter(Boolean);
}

function wordMatchesToken(word: string, token: string): boolean {
  if (/^\p{N}+$/u.test(word) || word.length >= MIN_SUBSTRING_WORD_LENGTH) {
    return token.includes(word);
  }
  return token.startsWith(word);
}

/**
 * True when every search word can be paired with its own distinct token (a bipartite matching,
 * found with augmenting paths -- a greedy pass can wrongly use up a token another word needed).
 */
function canMatchAllWords(
  words: Array<string>,
  tokens: Array<string>,
  matches: (word: string, token: string) => boolean,
): boolean {
  if (words.length > tokens.length) {
    return false;
  }
  const tokenOwner: Array<number> = new Array(tokens.length).fill(-1);

  function assign(wordIndex: number, visited: Array<boolean>): boolean {
    for (let t = 0; t < tokens.length; t++) {
      if (visited[t] || !matches(words[wordIndex], tokens[t])) {
        continue;
      }
      visited[t] = true;
      if (tokenOwner[t] === -1 || assign(tokenOwner[t], visited)) {
        tokenOwner[t] = wordIndex;
        return true;
      }
    }
    return false;
  }

  return words.every((_, wordIndex) => assign(wordIndex, new Array(tokens.length).fill(false)));
}

export function matchesSearchTerm(searchableValues: Array<string | null | undefined>, searchTerm: string): boolean {
  const words = tokenize(searchTerm);
  if (words.length === 0) {
    return true;
  }
  const tokens = searchableValues.flatMap((value) => tokenize(value));
  return canMatchAllWords(words, tokens, wordMatchesToken);
}

/**
 * How well a row's name fits the search, for ordering results while searching (lower is better):
 *  0 - the name is exactly the search ("i i i" for patient "i i i");
 *  1 - every search word is the start of its own word in the name;
 *  2 - every search word matches its own word in the name (the normal search rule);
 *  3 - the row matched only through its other fields (ID, phone, address, ...).
 */
export function searchRank(name: string | null | undefined, searchTerm: string): number {
  const words = tokenize(searchTerm);
  const nameTokens = tokenize(name);
  if (words.length === 0 || nameTokens.length === 0) {
    return 3;
  }
  if (words.length === nameTokens.length && words.join(' ') === nameTokens.join(' ')) {
    return 0;
  }
  if (canMatchAllWords(words, nameTokens, (word, token) => token.startsWith(word))) {
    return 1;
  }
  if (canMatchAllWords(words, nameTokens, wordMatchesToken)) {
    return 2;
  }
  return 3;
}

/**
 * Filters `rows` to those matching `searchTerm` and orders them best match first, keeping the
 * incoming order (e.g. newest first) between rows that match equally well. With no search term
 * the rows come back unchanged.
 */
export function searchAndRankRows<T>(
  rows: Array<T>,
  searchTerm: string,
  getName: (row: T) => string,
  getSearchableValues: (row: T) => Array<string | null | undefined>,
): Array<T> {
  if (tokenize(searchTerm).length === 0) {
    return rows;
  }
  return rows
    .filter((row) => matchesSearchTerm([getName(row), ...getSearchableValues(row)], searchTerm))
    .map((row, index) => ({ row, index, rank: searchRank(getName(row), searchTerm) }))
    .sort((a, b) => a.rank - b.rank || a.index - b.index)
    .map((entry) => entry.row);
}
