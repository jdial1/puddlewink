export const el = (tag, props = {}, ...children) => {
  const { style, ...rest } = props, n = Object.assign(document.createElement(tag), rest);
  if (style) n.style.cssText = style;
  n.append(...children);
  return n;
};
