/* 固定验收程序：两端用相同输入；位型由 Python 独立复算误差。 */
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#include "numeric_calculation.c"

int main(void) {
    /* 每个值与其微小增量都能精确表示为 binary64。 */
    static const double bases[] = {1.0, 2.0, 4.0, -1.0, -2.0, -4.0};
    static const double increments[] = {0x1p-24, 0x1p-23, 0x1p-22,
                                        -0x1p-24, -0x1p-23, -0x1p-22};
    for (int mode = 0; mode < 3; ++mode) {
        for (unsigned index = 0; index < sizeof(bases) / sizeof(bases[0]); ++index) {
            double result = calculate(bases[index], increments[index], mode);
            uint64_t bits = 0;
            memcpy(&bits, &result, sizeof(bits));
            printf("%d %u %016llx\n", mode, index, (unsigned long long)bits);
        }
    }
    return 0;
}
