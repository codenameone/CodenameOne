# A staticmethod called on an instance (AWFY Richards' self.append):
# called directly, the receiver only naming the class.


class Node:
    def __init__(self, v):
        self.v = v
        self.link = None


class Queue:
    def __init__(self):
        self.head = None

    @staticmethod
    def append(node, head):
        node.link = None
        if head is None:
            return node
        m = head
        while m.link is not None:
            m = m.link
        m.link = node
        return head

    def add(self, v):
        self.head = self.append(Node(v), self.head)

    def values(self):
        out = []
        n = self.head
        while n is not None:
            out.append(n.v)
            n = n.link
        return out


class Sub(Queue):
    @staticmethod
    def append(node, head):
        node.link = head
        return node


q = Queue()
s = Sub()
for i in range(5):
    q.add(i)
    s.add(i)
print(q.values(), s.values())
print(Queue.append(Node(9), None).v)
