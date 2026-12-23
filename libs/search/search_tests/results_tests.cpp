#include "testing/testing.hpp"

#include "search/result.hpp"
#include "search/reverse_geocoder.hpp"

#include "indexer/data_source.hpp"

#include <iterator>

namespace search_tests
{

UNIT_TEST(Results_Sorting)
{
  FrozenDataSource dataSource;
  MwmSet::MwmId const id = dataSource.Register(platform::LocalCountryFile::MakeForTesting("minsk-pass")).first;

  search::Results r;
  for (uint32_t i = 5; i != 0; --i)
  {
    search::Result res(m2::PointD::Zero(), {});
    res.FromFeature({id, i}, 0, 0, {});
    r.AddResultNoChecks(std::move(res));
  }

  for (auto it = r.begin(); it != r.end(); ++it)
  {
    auto const & result = *it;
    TEST_EQUAL(result.GetFeatureID().m_index, std::distance(it, r.end()), ());
    TEST_EQUAL(result.GetPositionInResults(), std::distance(r.begin(), it), ());
  }

  r.SortBy([](auto const & lhs, auto const & rhs) { return lhs.GetFeatureID().m_index < rhs.GetFeatureID().m_index; });

  for (auto it = r.begin(); it != r.end(); ++it)
  {
    auto const & result = *it;
    TEST_EQUAL(result.GetFeatureID().m_index, std::distance(r.begin(), it) + 1, ());
    TEST_EQUAL(result.GetPositionInResults(), std::distance(r.begin(), it), ());
  }
}

UNIT_TEST(Result_PrependCity)
{
  {
    search::Result r(m2::PointD::Zero(), {});
    r.SetAddress("Moscow, Russia");
    r.PrependCity("Moscow");
    TEST_EQUAL(r.GetAddress(), "Moscow, Russia", ());
  }

  {
    search::Result r(m2::PointD::Zero(), "улица Михася Лынькова");
    r.SetAddress("Минская область, Беларусь");
    r.PrependCity("Минск");
    TEST_EQUAL(r.GetAddress(), "Минск, Минская область, Беларусь", ());
  }
}

UNIT_TEST(Result_InsertCity)
{
  auto const insert = [](std::string address, size_t streetSize, std::string_view city)
  {
    search::Result r(m2::PointD::Zero(), {});
    r.SetAddress(std::move(address));
    r.InsertCity(city, streetSize);
    return r.GetAddress();
  };

  TEST_EQUAL(insert("12 Mill Lane, Ohio, USA", 12, "Akron"), "12 Mill Lane, Akron, Ohio, USA", ());
  TEST_EQUAL(insert("12 Mill Lane", 12, "Akron"), "12 Mill Lane, Akron", ());
  TEST_EQUAL(insert("12 Mill Lane, Akron, USA", 12, "Akron"), "12 Mill Lane, Akron, USA", ());
  TEST_EQUAL(insert("Ohio, USA", 0, "Akron"), "Akron, Ohio, USA", ());
}

UNIT_TEST(ReverseGeocoder_HouseNumberFirst)
{
  using RG = search::ReverseGeocoder;
  TEST(RG::IsHouseNumberFirst("US_Ohio_Akron"), ());
  TEST(RG::IsHouseNumberFirst("New Zealand North_Auckland"), ());
  TEST(!RG::IsHouseNumberFirst("Germany_Berlin"), ());
  TEST(!RG::IsHouseNumberFirst("USSR"), ());

  TEST_EQUAL(RG::JoinStreetAndHouse("Mill Lane", "12", true), "12 Mill Lane", ());
  TEST_EQUAL(RG::JoinStreetAndHouse("Mill Lane", "12", false), "Mill Lane, 12", ());
  TEST_EQUAL(RG::JoinStreetAndHouse("Mill Lane", "", true), "Mill Lane", ());
}
}  // namespace search_tests
