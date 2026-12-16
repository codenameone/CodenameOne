package webbench;

/** One record of the benchmark list. */
public final class Rec {
    private final int id;
    private final String name;
    private final String email;
    private final String company;
    private final String city;
    private final String notes;

    public Rec(int id, String name, String email, String company, String city, String notes) {
        this.id = id;
        this.name = name;
        this.email = email;
        this.company = company;
        this.city = city;
        this.notes = notes;
    }

    public int getId() { return id; }
    public String getName() { return name; }
    public String getEmail() { return email; }
    public String getCompany() { return company; }
    public String getCity() { return city; }
    public String getNotes() { return notes; }
}
