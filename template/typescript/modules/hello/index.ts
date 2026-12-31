export function sayHello(name: string): string {
  return "Hello, " + name + " from TypeScript module!";
}

registerExports("hello", [{
  name: "sayHello",
  description: "Greets a person",
  parameters: [{ name: "name", type: "string", description: "Whom to greet" }],
  readOnly: true
}]);
