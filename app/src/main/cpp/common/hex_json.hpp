#pragma once

#include <cstdint>
#include <span>
#include <string>
#include <string_view>

namespace splicer {

int HexNibble(char c);
std::string PtrToHex(uintptr_t value);
std::string BytesToHex(std::span<const uint8_t> data);
std::string JsonEscape(std::string_view input);
bool ConstantTimeEquals(std::string_view a, std::string_view b);
const char* CurrentAbiName();

} // namespace splicer
