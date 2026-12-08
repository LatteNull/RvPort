/* MPFR 256-bit 独立参考：输出精确二进制有效数与指数。 */
#include <mpfr.h>
#include <stdio.h>

int main(void) {
    static const double bases[] = {1.0, 2.0, 4.0, -1.0, -2.0, -4.0};
    static const double increments[] = {0x1p-24, 0x1p-23, 0x1p-22,
                                        -0x1p-24, -0x1p-23, -0x1p-22};
    mpfr_t base, increment, result;
    mpfr_inits2(256, base, increment, result, (mpfr_ptr)0);
    for (unsigned index = 0; index < sizeof(bases) / sizeof(bases[0]); ++index) {
        mpfr_set_d(base, bases[index], MPFR_RNDN);
        mpfr_set_d(increment, increments[index], MPFR_RNDN);
        mpfr_add(result, base, increment, MPFR_RNDN);
        mpfr_exp_t exponent;
        char *digits = mpfr_get_str(NULL, &exponent, 2, 0, result, MPFR_RNDN);
        printf("%u %s %ld\n", index, digits, (long)exponent);
        mpfr_free_str(digits);
    }
    mpfr_clears(base, increment, result, (mpfr_ptr)0);
    return 0;
}
