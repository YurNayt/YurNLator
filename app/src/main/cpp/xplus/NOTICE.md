X++ comes from [Winlator Ludashi 5.0 by StevenMXZ](https://github.com/StevenMXZ/Winlator-Ludashi/tree/88d076dbd3c8353d7282472670b3eef088b26368/app/src/main/cpp)
under GPL-3.0. This includes the native server, Vulkan renderer, WFG, display
protocol and the adapted Java NativeX11View, NativeX11InputProxy,
VulkanRendererControls and NativeX11Component. YurNLator builds these in a
separate target, uses its existing adrenotools and connects its input,
HUD and session lifecycle. See the repository LICENSE, third_party notices,
WFG license and individual source headers for additional attribution.
