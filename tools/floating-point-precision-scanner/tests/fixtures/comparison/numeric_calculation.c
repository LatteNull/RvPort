/* 固定验收计算；单独分析此边界，驱动程序负责输出位型。 */
double calculate(double base, double increment, int mode) {
#if defined(__riscv)
    const int narrow = mode == 0 || mode == 2;
#else
    const int narrow = mode == 1 || mode == 2;
#endif
    if (narrow) {
        volatile float a = (float)base;
        volatile float b = (float)increment;
        volatile float result = a + b;
        return (double)result;
    }
    return base + increment;
}
